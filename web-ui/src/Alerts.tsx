import { useState } from 'react';
import { loadAlerts } from './alertsApi.ts';
import type { Alert } from './api.ts';
import { formatDate } from './format.ts';
import { useReloadable } from './usePortfolio.ts';

const SHOWN = 3;

export function Alerts() {
  const loaded = useReloadable(loadAlerts);
  return <AlertsView alerts={loaded.value} failed={loaded.failed} />;
}

export function AlertsView({ alerts, failed }: { alerts: Alert[] | null; failed: boolean }) {
  if (failed) {
    return (
      <p className="warnbox" role="alert">
        Alerts could not be checked. This is not an all clear.
      </p>
    );
  }
  if (alerts === null) {
    return (
      <p className="lab" role="status">
        Checking for alerts&hellip;
      </p>
    );
  }
  return (
    <>
      <Group title="Needs you" kind="alerts act-now" alerts={alerts.filter((alert) => alert.severity === 'ACT')} />
      <Group title="Worth knowing" kind="alerts" alerts={alerts.filter((alert) => alert.severity !== 'ACT')} />
    </>
  );
}

function Group({ title, kind, alerts }: { title: string; kind: string; alerts: Alert[] }) {
  const [all, setAll] = useState(false);
  if (alerts.length === 0) {
    return null;
  }
  return (
    <section className={kind} aria-label={title}>
      <h2>{title}</h2>
      <ul>
        {(all ? alerts : alerts.slice(0, SHOWN)).map((alert, index) => (
          <li key={index}>
            <div>
              <b>{alert.title}</b>
              <p>{alert.whatToDo}</p>
              {alert.asOf && <p className="lab">{formatDate(alert.asOf)}</p>}
            </div>
            <a href={alert.href} aria-label={`Open: ${alert.title}`}>
              Open &rarr;
            </a>
          </li>
        ))}
      </ul>
      {!all && alerts.length > SHOWN && (
        <button type="button" className="linklike" onClick={() => setAll(true)}>
          Show {alerts.length - SHOWN} more
        </button>
      )}
    </section>
  );
}
