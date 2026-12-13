import {Component, computed, inject, linkedSignal, signal, ChangeDetectionStrategy} from '@angular/core';
import {JsonPipe} from '@angular/common';
import {ActivatedRoute, Router, RouterLink} from '@angular/router';
import {toSignal} from '@angular/core/rxjs-interop';
import {AppService} from '../../service/app.service';
import {FlowEditorService} from '../../service/flow-editor.service';
import {FlowConfig} from '../../model/flow-config';
import {destination, resolverSteps} from '../../model/flow-steps';
import {IconName, IconComponent} from '../../icon.component';

export {resolverSteps};

type FlowGroup = ReturnType<typeof groupFlows>[number];
type ResolvedStep = ReturnType<typeof resolverSteps>[number];

interface TopoNode {
  flowId: string; nodeName: string; stepKey: string; name: string;
  x: number; y: number; w: number; h: number;
  meta: string; title: string; subtitle: string; icon: IconName;
  value: unknown; destination: string; inactive: boolean; sink: boolean;
}

interface TopoEdge { d: string; flowId: string; }

interface TopoLane { flowId: string; nodeName: string; count: number; x: number; y: number; flow: FlowConfig; }

interface TopoGroup {
  namespace: string; width: number; height: number;
  source: {x: number; y: number; w: number; h: number; title: string; subtitle: string; badge: string};
  lanes: TopoLane[]; nodes: TopoNode[]; edges: TopoEdge[];
}

interface Selection { id: string; node: string; key: string; value: unknown; name?: string; disabled?: boolean; destination?: string; }

const PAD = 20, SOURCE_W = 170, SOURCE_H = 94, STEP_H = 80, STEP_GAP = 32, LANE_GAP = 154;
const CHAIN_X = PAD + SOURCE_W + 40;

export function groupFlows(flows: FlowConfig[], filter: string) {
  const groups = new Map<string, FlowConfig[]>();
  const term = filter.trim().toLowerCase();
  for (const flow of flows) {
    const namespace = [flow.source, flow.schema, flow.name].join('.');
    const fields = [namespace, flow._id, ...flow.node_list.flatMap(node => [
      node.node_name, destination('export_to_rdb', node['export_to_rdb']), destination('export_to_mq', node['export_to_mq']),
      destination('export_to_http', node['export_to_http']), destination('export_to_redis', node['export_to_redis'])
    ])];
    if (!fields.some(field => field.toLowerCase().includes(term))) continue;
    if (!groups.has(namespace)) groups.set(namespace, []);
    groups.get(namespace)!.push(flow);
  }
  return Array.from(groups, ([namespace, configs]) => ({
    namespace,
    flows: configs.map(config => ({
      config, id: config._id,
      nodes: config.node_list.map(node => ({name: node.node_name, steps: resolverSteps(node)}))
    }))
  }));
}

function stepWidth(step: ResolvedStep) {
  return step.destination ? 168 : step.name.length >= 5 ? 142 : 134;
}

function edgePath(x1: number, y1: number, x2: number, y2: number) {
  if (Math.abs(y1 - y2) < 2) return `M ${x1} ${y1} L ${x2} ${y2}`;
  const bend = Math.max(30, (x2 - x1) * 0.55);
  return `M ${x1} ${y1} C ${x1 + bend} ${y1}, ${x2 - bend} ${y2}, ${x2} ${y2}`;
}

function layout(group: FlowGroup): TopoGroup {
  const nodes: TopoNode[] = [];
  const lanes: TopoLane[] = [];
  const edges: TopoEdge[] = [];
  const firsts: {flowId: string; x: number; y: number}[] = [];
  let laneTop = 50;
  let maxRight = CHAIN_X;

  for (const flow of group.flows) {
    for (const node of flow.nodes) {
      let x = CHAIN_X;
      let previous: {right: number; y: number} | null = null;
      for (const step of node.steps) {
        const w = stepWidth(step);
        const cy = laneTop + STEP_H / 2;
        nodes.push({
          flowId: flow.id, nodeName: node.name, stepKey: step.key, name: step.name,
          x, y: laneTop, w, h: STEP_H,
          meta: step.destination ? '输出目标' : '处理步骤',
          title: step.name, subtitle: step.destination || step.key,
          icon: step.icon, value: step.value, destination: step.destination || '',
          inactive: step.disabled, sink: !!step.destination
        });
        if (previous) edges.push({d: edgePath(previous.right, previous.y, x, cy), flowId: flow.id});
        else firsts.push({flowId: flow.id, x, y: cy});
        previous = {right: x + w, y: cy};
        x += w + STEP_GAP;
      }
      maxRight = Math.max(maxRight, x - STEP_GAP);
      lanes.push({flowId: flow.id, nodeName: node.name, count: node.steps.length, x: CHAIN_X, y: laneTop, flow: flow.config});
      laneTop += LANE_GAP;
    }
  }

  const lastTop = laneTop - LANE_GAP;
  const height = Math.max(lastTop + STEP_H + 42, 300);
  const width = Math.max(maxRight + PAD, 520);
  const center = firsts.length ? (firsts[0].y + firsts[firsts.length - 1].y) / 2 : 120;
  const source = {
    x: PAD, y: Math.round(center - SOURCE_H / 2), w: SOURCE_W, h: SOURCE_H,
    title: group.namespace, subtitle: `canal 消息 · ${group.flows.length} 条数据流`, badge: '接入'
  };
  firsts.forEach((first, index) => {
    const sy = source.y + source.h * (index + 1) / (firsts.length + 1);
    edges.push({d: edgePath(source.x + source.w, sy, first.x, first.y), flowId: first.flowId});
  });
  return {namespace: group.namespace, width, height, source, lanes, nodes, edges};
}

@Component({
  selector: 'app-flow-list',
  imports: [JsonPipe, IconComponent, RouterLink],
  templateUrl: './flow-list.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './flow-list.component.css'
})
export class FlowListComponent {
  readonly app = inject(AppService);
  readonly editor = inject(FlowEditorService);
  private readonly router = inject(Router);
  private readonly params = toSignal(inject(ActivatedRoute).queryParamMap, {requireSync: true});
  readonly focus = computed(() => this.params().get('flow') ?? '');
  readonly query = signal('');
  readonly groups = computed(() => {
    const flows = this.app.flows().filter(item => !this.focus() || item._id === this.focus());
    return groupFlows(flows, this.focus() ? '' : this.query());
  });
  readonly graphs = computed(() => this.groups().map(group => layout(group)));
  readonly total = computed(() => this.groups().reduce((count, group) => count + group.flows.length, 0));
  readonly selected = linkedSignal<Selection | undefined>(() => {
    const node = this.params().get('node');
    const key = this.params().get('step');
    if (!node || !key) return;
    const config = this.app.flows().find(item => item._id === this.focus());
    const target = config?.node_list.find(item => item.node_name === node);
    if (target && Object.hasOwn(target, key)) return {id: this.focus(), node, key, value: target[key]};
    return;
  });

  pick(node: TopoNode) {
    this.selected.set({
      id: node.flowId, node: node.nodeName, key: node.stepKey, value: node.value,
      name: node.name, disabled: node.inactive, destination: node.destination
    });
  }

  isSelected(node: TopoNode) {
    const current = this.selected();
    return !!current && current.id === node.flowId && current.node === node.nodeName && current.key === node.stepKey;
  }

  hasParams(value: unknown) {
    if (value === null || typeof value !== 'object') return typeof value === 'string' && value.length > 0;
    return Object.keys(value as object).length > 0;
  }

  search(term: string) {
    if (this.focus()) this.router.navigate(['/flow-list']);
    this.query.set(term);
    this.selected.set(undefined);
  }
}
