import { describe, expect, it } from "vitest";
import { groupFlows, resolverSteps } from './flow-list.component';
import { summarize } from '../../model/execution';
import { rate } from '../../model/app-status-data';
import { parseFlow } from '../config/flow-config/flow-config-edit-dialog.component';

describe('Flow console', () => {
    const node = { node_name: 'transform', simple_convert: {}, filter: 'true', resolve_order: ['filter'] };
    const flow = { _id: 'orders', source: 'demo', schema: 'db', name: 'orders', node_list: [node] };

    it('groups by namespace and filters by node or flow', () => {
        const flows = [flow, { ...flow, _id: 'other' }];
        expect(groupFlows(flows, 'TRANSFORM')[0].flows.length).toBe(2);
        expect(groupFlows(flows, 'other')[0].flows.length).toBe(1);
        expect(groupFlows(flows, 'absent')).toEqual([]);
    });

    it('uses custom resolver order without rendering metadata', () => {
        expect(resolverSteps(node).map(s => s.key)).toEqual(['filter', 'simple_convert']);
    });

    it('uses elapsed time for rates and tolerates resets and missing counters', () => {
        expect(rate({ a: 10 }, { a: 5 }, 2500)).toBe(2);
        expect(rate({ a: 1 }, { a: 10 }, 1000)).toBe(0);
        expect(rate({}, {}, 0)).toBe(0);
    });

    it('finds destination tables and keeps disabled steps visible', () => {
        const pipeline = { ...node, simple_copy_fields: false, export_to_rdb: { target_schema: 'sales', target_table: 'purchases' } };
        const steps = groupFlows([{ ...flow, node_list: [pipeline] }], 'PURCHASES')[0].flows[0].nodes[0].steps;
        expect(steps.find(step => step.key === 'simple_copy_fields')?.disabled).toBe(true);
        expect(steps.find(step => step.key === 'export_to_rdb')?.destination).toBe('master.sales.purchases');
    });

    it('weights durations by execution and includes idle seconds in throughput', () => {
        const samples = [
            { success: 2, filtered: 1, failed: 0, durationMicros: 3000, timestamp: 0 },
            { success: 0, filtered: 0, failed: 1, durationMicros: 9000, timestamp: 1000 },
            { success: 0, filtered: 0, failed: 0, durationMicros: 0, timestamp: 2000 }
        ];
        expect(summarize(samples)).toEqual({ count: 4, failed: 1, filtered: 1, latency: 3, throughput: 4 / 3, successRate: 50 });
        expect(summarize([]).latency).toBeNull();
        expect(summarize([]).successRate).toBeNull();
    });

    it('preserves extra JSON fields and blocks invalid ids and nodes', () => {
        const config = { ...flow, custom: { enabled: true } };
        expect(parseFlow(JSON.stringify(config))).toEqual(config);
        expect(() => parseFlow(JSON.stringify(config), 'another_id')).toThrow();
        expect(() => parseFlow(JSON.stringify({ ...flow, node_list: [null] }))).toThrow();
    });
});
