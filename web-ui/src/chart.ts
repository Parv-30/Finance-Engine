import { useEffect, type RefObject } from 'react';
import uPlot from 'uplot';
import { formatTick } from './format.ts';

const HEIGHT = 260;
const DAY = 86_400;
const STEPS = [1, 2, 7, 14, 30, 60, 90, 180, 365, 730, 1825, 3650].map((days) => days * DAY);

export interface Plot {
  data: uPlot.AlignedData;
  series: (colour: (name: string) => string) => uPlot.Series[];
  tick: (value: number) => string;
  onPoint: (index: number | null) => void;
}

/** The canvas cannot follow CSS, so it is drawn again with the new colours when the theme changes. */
export function useChart(host: RefObject<HTMLDivElement | null>, plot: () => Plot, changes: unknown[]) {
  useEffect(() => {
    const element = host.current!;
    const colour = (name: string) => getComputedStyle(element).getPropertyValue(name).trim();
    const { data, series, tick, onPoint } = plot();
    const axis = {
      stroke: colour('--muted'),
      font: '12px "Segoe UI", system-ui, sans-serif',
      grid: { stroke: colour('--grid'), width: 1 },
      ticks: { show: false },
    };
    const options: uPlot.Options = {
      width: element.clientWidth,
      height: HEIGHT,
      tzDate: (seconds) => uPlot.tzDate(new Date(seconds * 1000), 'Etc/UTC'),
      legend: { show: false },
      cursor: { y: false, drag: { x: false, y: false } },
      axes: [
        {
          ...axis,
          grid: { show: false },
          incrs: STEPS,
          space: 90,
          values: (_, splits, __, ___, step) => splits.map((seconds) => formatTick(seconds, step)),
        },
        { ...axis, size: 96, values: (_, splits) => splits.map(tick) },
      ],
      series: [{}, ...series(colour)],
      hooks: { setCursor: [(chart) => onPoint(chart.cursor.idx ?? null)] },
    };
    const chart = new uPlot(options, data, element);
    const resize = new ResizeObserver(() => chart.setSize({ width: element.clientWidth, height: HEIGHT }));
    resize.observe(element);
    return () => {
      resize.disconnect();
      chart.destroy();
      onPoint(null);
    };
  }, changes);
}
