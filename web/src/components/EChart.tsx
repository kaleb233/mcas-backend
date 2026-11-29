import { useComputedColorScheme } from '@mantine/core';
import { BarChart, HeatmapChart, LineChart, ScatterChart } from 'echarts/charts';
import {
  DataZoomComponent,
  GridComponent,
  LegendComponent,
  MarkAreaComponent,
  MarkLineComponent,
  TooltipComponent,
  VisualMapComponent,
} from 'echarts/components';
import * as echarts from 'echarts/core';
import { CanvasRenderer, SVGRenderer } from 'echarts/renderers';
import { useEffect, useRef } from 'react';

echarts.use([
  LineChart,
  BarChart,
  ScatterChart,
  HeatmapChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  DataZoomComponent,
  MarkLineComponent,
  MarkAreaComponent,
  VisualMapComponent,
  CanvasRenderer,
  SVGRenderer,
]);

export type ChartOption = echarts.EChartsCoreOption;

/**
 * Minimal ECharts wrapper: re-applies options on change, resizes with its container, follows the colour scheme.
 * For print: `renderer="svg"` (sharp on paper), `light` (paper is white whatever the app shows) and a fixed `width`.
 */
export function EChart({
  option,
  height = 260,
  width,
  renderer = 'canvas',
  light = false,
}: {
  option: ChartOption;
  height?: number;
  width?: number;
  renderer?: 'canvas' | 'svg';
  light?: boolean;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const chart = useRef<echarts.ECharts | null>(null);
  const computed = useComputedColorScheme('light');
  const scheme = light ? 'light' : computed;

  useEffect(() => {
    if (!ref.current) return;
    const instance = echarts.init(ref.current, scheme === 'dark' ? 'dark' : undefined, { renderer, width, height: width ? height : undefined });
    chart.current = instance;
    const observer = new ResizeObserver(() => instance.resize());
    observer.observe(ref.current);
    return () => {
      observer.disconnect();
      instance.dispose();
      chart.current = null;
    };
  }, [scheme, renderer, width, height]);

  useEffect(() => {
    chart.current?.setOption({ backgroundColor: 'transparent', ...option }, { notMerge: true });
  }, [option, scheme]);

  return <div ref={ref} style={{ width: width ?? '100%', height }} />;
}
