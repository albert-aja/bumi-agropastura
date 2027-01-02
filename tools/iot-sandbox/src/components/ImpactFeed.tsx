import React from 'react';
import type { ImpactSummary, IngestResult } from '../types';

interface ImpactFeedProps {
  lastIngest: IngestResult | null;
  lastNotes: string[];
  impact: ImpactSummary | null;
  rawError: string | null;
  rawPayloadDebug: unknown;
}

const MAIN_APP_BASE = 'http://localhost:5173';

export const ImpactFeed: React.FC<ImpactFeedProps> = ({
  lastIngest,
  lastNotes,
  impact,
  rawError,
  rawPayloadDebug,
}) => {
  return (
    <aside className="impact-feed">
      <div className="impact-header">
        <h2>Live System Impact</h2>
        <div className="quick-links">
          <a href={`${MAIN_APP_BASE}/sensors`} target="_blank" rel="noreferrer">Sensors ↗</a>
          <a href={`${MAIN_APP_BASE}/alerts`} target="_blank" rel="noreferrer">Alerts ↗</a>
          <a href={`${MAIN_APP_BASE}/irrigation`} target="_blank" rel="noreferrer">Irrigation ↗</a>
          <a href={`${MAIN_APP_BASE}/livestock`} target="_blank" rel="noreferrer">Livestock ↗</a>
        </div>
      </div>

      {rawError && (
        <div className="card card-error">
          <strong>Request Error / Rejection</strong>
          <pre>{rawError}</pre>
        </div>
      )}

      {lastIngest && (
        <div className="card">
          <h3>Last Ingest Result</h3>
          <div className="stat-row">
            <span className="pill pill-ok">Accepted: {lastIngest.accepted}</span>
            <span className="pill pill-muted">Duplicates: {lastIngest.duplicates}</span>
            <span className={`pill ${lastIngest.rejected.length > 0 ? 'pill-warn' : 'pill-muted'}`}>
              Rejected/Missing: {lastIngest.rejected.length}
            </span>
          </div>
          {lastIngest.rejected.length > 0 && (
            <ul className="mini-list">
              {lastIngest.rejected.slice(0, 8).map((r, i) => (
                <li key={i}>
                  <code>#{r.index}</code> → <strong>{r.reason}</strong>
                </li>
              ))}
            </ul>
          )}
          {lastNotes.length > 0 && (
            <ul className="mini-list muted">
              {lastNotes.map((n, i) => (
                <li key={i}>{n}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      {impact ? (
        <>
          <div className="card">
            <h3>Evaluation Pass</h3>
            <div className="stat-row">
              <span>Aggregated Features: <strong>{impact.aggregatedFeatures}</strong></span>
              <span>Jobs Processed: <strong>{impact.jobsProcessed}</strong></span>
              <span>Pending Jobs: <strong>{impact.remainingPendingJobs}</strong></span>
            </div>
            {impact.jobDrainCapped && (
              <p className="warn-text">Job drain hit pass/time cap; click Evaluate Now again to finish.</p>
            )}
          </div>

          <div className="card">
            <h3>Open Alerts ({impact.openAlerts.length})</h3>
            {impact.openAlerts.length === 0 ? (
              <p className="muted">No open alerts.</p>
            ) : (
              <ul className="mini-list">
                {impact.openAlerts.map((a) => (
                  <li key={a.id} className="alert-item">
                    <span className={`sev sev-${a.severity.toLowerCase()}`}>{a.severity}</span>
                    <strong>{a.code}</strong> — {a.message}
                  </li>
                ))}
              </ul>
            )}
            {impact.recentResolvedAlerts.length > 0 && (
              <>
                <h4>Recently Resolved ({impact.recentResolvedAlerts.length})</h4>
                <ul className="mini-list muted">
                  {impact.recentResolvedAlerts.map((a) => (
                    <li key={a.id}>
                      <strong>{a.code}</strong> — {a.message}
                    </li>
                  ))}
                </ul>
              </>
            )}
          </div>

          <div className="card">
            <h3>Suggested Irrigation Plans ({impact.suggestedIrrigationPlans.length})</h3>
            {impact.suggestedIrrigationPlans.length === 0 ? (
              <p className="muted">No planned irrigation schedules.</p>
            ) : (
              <ul className="mini-list">
                {impact.suggestedIrrigationPlans.map((p) => (
                  <li key={p.id}>
                    <strong>{p.planDate}</strong> · {p.plannedDepthMm} mm ({p.source})
                    {p.note ? ` — ${p.note}` : ''}
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div className="card">
            <h3>Paddock Geofence Status ({impact.paddockAlarms.length})</h3>
            {impact.paddockAlarms.length === 0 ? (
              <p className="muted">No active grazing animals.</p>
            ) : (
              <ul className="mini-list">
                {impact.paddockAlarms.map((pa) => (
                  <li key={pa.animalId}>
                    <strong>{pa.animalTag}</strong> ({pa.paddockName}) →{' '}
                    <span className={`pill ${pa.alertStatus === 'OPEN' ? 'pill-warn' : 'pill-ok'}`}>
                      {pa.alertStatus ?? 'INSIDE / OK'}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <div className="card">
            <h3>Latest Calculation Results ({impact.latestCalcResults.length})</h3>
            {impact.latestCalcResults.length === 0 ? (
              <p className="muted">No calculation results yet.</p>
            ) : (
              <ul className="mini-list">
                {impact.latestCalcResults.slice(0, 6).map((c) => (
                  <li key={c.runId}>
                    <code>{c.moduleKey}</code> ({c.acceptanceStatus}) · flags:{' '}
                    <code>{JSON.stringify(c.flags)}</code>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </>
      ) : (
        <div className="card">
          <p className="muted">Inject telemetry/positions or click <strong>Evaluate Now</strong> to view live system impact.</p>
        </div>
      )}

      {rawPayloadDebug != null && (
        <details className="card json-inspector">
          <summary>Raw JSON Inspector</summary>
          <pre>{JSON.stringify(rawPayloadDebug, null, 2)}</pre>
        </details>
      )}
    </aside>
  );
};

