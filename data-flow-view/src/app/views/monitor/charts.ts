import {use} from 'echarts/core';
import {LineChart, BarChart} from 'echarts/charts';
import {GridComponent, LegendComponent, TooltipComponent, ToolboxComponent} from 'echarts/components';
import {CanvasRenderer} from 'echarts/renderers';

use([LineChart, BarChart, GridComponent, LegendComponent, TooltipComponent, ToolboxComponent, CanvasRenderer]);
export {init} from 'echarts/core';
