import { useRef, useState } from 'react';
import type { NavPoint } from './api.ts';
import { useChart } from './chart.ts';
import { formatDate, formatNav, formatPriceTick } from './format.ts';

export function PriceChart({ points, theme }: { points: NavPoint[]; theme: string }) {
  const host = useRef<HTMLDivElement>(null);
  const [pointed, setPointed] = useState<NavPoint | null>(null);

  useChart(
    host,
    () => ({
      // Number is used to place the line only; the prices shown are the text from the server.
      data: [points.map((point) => Date.parse(point.date) / 1000), points.map((point) => Number(point.nav))],
      series: (colour) => [{ stroke: colour('--ink'), width: 2, points: { show: points.length === 1 } }],
      tick: formatPriceTick,
      onPoint: (index) => setPointed(index === null ? null : points[index]),
    }),
    [points, theme],
  );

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
