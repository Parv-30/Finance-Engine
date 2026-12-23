import { useMemo, useRef, useState } from 'react';
import type { HistoryPoint } from './api.ts';
import { useChart } from './chart.ts';
import { formatDate } from './format.ts';
import { formatMoney, inRange, RANGES, type Range } from './portfolio.ts';

/** A label of the money axis. Only the axis uses a number; amounts are shown from their text. */
const tick = (value: number) => `\u20B9 ${value.toLocaleString('en-IN', { maximumFractionDigits: 0 })}`;

export function ValueChart({ history, theme }: { history: HistoryPoint[]; theme: string }) {
  const [range, setRange] = useState<Range>('1Y');
  const points = useMemo(() => inRange(history, range), [history, range]);
  const host = useRef<HTMLDivElement>(null);
  const [pointed, setPointed] = useState<HistoryPoint | null>(null);

  useChart(
    host,
    () => ({
      // Number is used to place the lines only.
      data: [
        points.map((point) => Date.parse(point.date) / 1000),
        points.map((point) => Number(point.value)),
        points.map((point) => Number(point.invested)),
      ],
      series: (colour) => [
        { stroke: colour('--ink'), width: 2.5, points: { show: points.length === 1 } },
        { stroke: colour('--dash'), width: 1.5, dash: [6, 5], points: { show: points.length === 1 } },
      ],
      tick,
      onPoint: (index) => setPointed(index === null ? null : points[index]),
    }),
    [points, theme],
  );

  const span = `${formatDate(points[0].date)} to ${formatDate(points[points.length - 1].date)}`;
  return (
    <figure className="chart">
      <div className="legend lab">
        <span>
          <span className="key" /> Value <span className="key dashed" /> Invested
        </span>
        <span role="group" aria-label="Time shown">
          {RANGES.map((name) => (
            <button key={name} type="button" className="range" aria-pressed={name === range} onClick={() => setRange(name)}>
              {name}
            </button>
          ))}
        </span>
      </div>
      <div ref={host} role="img" aria-label={`Graph of value and amount invested from ${span}`} />
      <figcaption className="lab">
        {pointed
          ? `${formatDate(pointed.date)}: value ${formatMoney(pointed.value)}, invested ${formatMoney(pointed.invested)}`
          : span}
      </figcaption>
    </figure>
  );
}
