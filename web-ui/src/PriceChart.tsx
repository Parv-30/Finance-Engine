import { useEffect, useRef, useState } from 'react';
import uPlot from 'uplot';
import type { NavPoint } from './api.ts';
import { formatDate, formatNav, formatTick } from './format.ts';

const HEIGHT = 260;
const DAY = 86_400;
const STEPS = [1, 2, 7, 14, 30, 60, 90, 180, 365, 730, 1825, 3650].map((days) => days * DAY);

/** The canvas cannot follow CSS, so it is drawn again with the new colours when the theme changes. */
export function PriceChart({ points, theme }: { points: NavPoint[]; theme: string }) {
  const host = useRef<HTMLDivElement>(null);
  const [pointed, setPointed] = useState<NavPoint | null>(null);

  useEffect(() => {
    const element = host.current!;
    const colour = (name: string) => getComputedStyle(element).getPropertyValue(name).trim();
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
        { ...axis, size: 76, values: (_, splits) => splits.map((value) => value.toLocaleString('en-IN')) },
      ],
      series: [{}, { stroke: colour('--ink'), width: 2, points: { show: points.length === 1 } }],
      hooks: {
        setCursor: [(chart) => setPointed(chart.cursor.idx == null ? null : points[chart.cursor.idx])],
      },
    };
    // Number is used to place the line only; the prices shown are the text from the server.
    const data: uPlot.AlignedData = [
      points.map((point) => Date.parse(point.date) / 1000),
      points.map((point) => Number(point.nav)),
    ];
    const chart = new uPlot(options, data, element);
    const resize = new ResizeObserver(() => chart.setSize({ width: element.clientWidth, height: HEIGHT }));
    resize.observe(element);
    return () => {
      resize.disconnect();
      chart.destroy();
    };
  }, [points, theme]);

  const range = `${formatDate(points[0].date)} to ${formatDate(points[points.length - 1].date)}`;
  return (
    <figure className="chart">
      <div ref={host} role="img" aria-label={`Graph of the NAV from ${range}`} />
      <figcaption className="lab">
        {pointed ? `${formatDate(pointed.date)}: ${formatNav(pointed.nav)}` : `Prices from ${range}`}
      </figcaption>
    </figure>
  );
}
