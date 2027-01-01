import { useEffect, useState } from 'react';
import { History, RefreshCw, RotateCcw, Target } from 'lucide-react';
import { extApi } from '../../services/extendedApi';
import type { EtaAccuracyReport, EtaDataSource, EtaRetrainStatus } from '../../types/extended';
import { ROUTE_TYPE_LABELS, formatDateTime, formatEtaRange } from '../../utils/status';
import { Alert, Badge, Tabs, btnGhost, btnPrimary, errMsg } from '../ui';

const OUTCOME = {
  ON_TIME: { label: 'Đúng', tone: 'green' },
  EARLY: { label: 'Sớm', tone: 'blue' },
  LATE: { label: 'Trễ', tone: 'red' },
} as const;

const SOURCE_LABEL: Record<EtaDataSource, string> = { ORDER: 'đơn thật', SIMULATED: 'đơn mô phỏng' };
const pct = (v: number | null) => (v === null ? '—' : `${(v * 100).toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`);
const hours = (v: number) => `${v.toLocaleString('vi-VN', { maximumFractionDigits: 2 })} giờ`;

/** Vòng phản hồi của mô hình ETA: so dự báo với ngày giao thật, rồi học lại từ các đơn đã giao. */
export function EtaLearningPanel({ onModelChanged }: { onModelChanged: () => void }) {
  const [source, setSource] = useState<EtaDataSource>('ORDER');
  const [report, setReport] = useState<EtaAccuracyReport | null>(null);
  const [status, setStatus] = useState<EtaRetrainStatus | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setReport(null);
    setError(null);
    extApi
      .etaAccuracy(source)
      .then((r) => active && setReport(r))
      .catch((e) => active && setError(errMsg(e, 'Không tải được tỷ lệ dự báo đúng')));
    return () => {
      active = false;
    };
  }, [source]);

  useEffect(() => {
    extApi.etaRetrainStatus().then(setStatus).catch(() => {});
  }, []);

  // Huấn luyện chạy nền khoảng vài chục giây: hỏi trạng thái mỗi 2 giây cho tới khi xong
  const running = status?.running ?? false;
  useEffect(() => {
    if (!running) return;
    const timer = window.setInterval(() => {
      extApi
        .etaRetrainStatus()
        .then((s) => {
          setStatus(s);
          if (!s.running) onModelChanged();
        })
        .catch(() => {});
    }, 2000);
    return () => window.clearInterval(timer);
  }, [running]);

  const run = async (fn: () => Promise<EtaRetrainStatus>) => {
    setBusy(true);
    setError(null);
    try {
      setStatus(await fn());
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  const reset = () => {
    if (!window.confirm('Bỏ bản đã học và quay về mô hình gốc?')) return;
    run(async () => {
      const s = await extApi.etaModelReset();
      onModelChanged();
      return s;
    });
  };

  const last = status?.history[0];

  return (
    <div className="mt-6 rounded-2xl border border-emerald-200 bg-white p-5 shadow-sm">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
        <div>
          <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
            <Target className="h-5 w-5 text-emerald-600" /> Dự báo so với thực tế
          </h2>
          <p className="mt-0.5 text-xs text-slate-600">
            Mỗi đơn giao xong được so với khoảng ngày đã báo cho khách. Mô hình đang dùng:{' '}
            <b>{!status ? '…' : status.activeVersion === 0 ? 'bản gốc' : `bản học thêm số ${status.activeVersion}`}</b>
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {status && status.activeVersion > 0 && (
            <button type="button" onClick={reset} disabled={busy || running} className={btnGhost}>
              <RotateCcw className="h-4 w-4" /> Về bản gốc
            </button>
          )}
          <button
            type="button"
            onClick={() => run(() => extApi.etaRetrain(source))}
            disabled={busy || running || !report}
            className={btnPrimary}
          >
            <RefreshCw className={`h-4 w-4 ${running ? 'animate-spin' : ''}`} />
            {running ? 'Đang huấn luyện…' : `Học lại từ ${report?.trainableOrders ?? 0} ${SOURCE_LABEL[source]}`}
          </button>
        </div>
      </div>

      <div className="mt-3">
        <Tabs<EtaDataSource>
          tabs={[
            { key: 'ORDER', label: 'Đơn thật' },
            { key: 'SIMULATED', label: 'Đơn mô phỏng' },
          ]}
          value={source}
          onChange={setSource}
        />
      </div>

      {source === 'SIMULATED' && (
        <p className="mt-2 text-xs font-semibold text-amber-800">
          Dữ liệu mô phỏng để trình diễn, không phải đơn giao thật và không tính vào doanh thu hay COD.
        </p>
      )}
      {error && <div className="mt-3"><Alert kind="error" onClose={() => setError(null)}>{error}</Alert></div>}
      {status?.error && <div className="mt-3"><Alert kind="error">{status.error}</Alert></div>}

      <div role="status">
        {last && !running && (
          <div className={`mt-3 rounded-xl border p-3 text-xs ${last.promoted ? 'border-emerald-200 bg-emerald-50 text-emerald-900' : 'border-slate-200 bg-slate-50 text-slate-700'}`}>
            <b>
              <History className="mr-1 inline h-3.5 w-3.5" />
              Lần học gần nhất ({formatDateTime(last.finishedAt)}, {SOURCE_LABEL[last.source]}):{' '}
              {last.promoted ? `đã dùng bản mới số ${last.version}` : 'giữ bản cũ vì bản mới không sai ít hơn'}
            </b>
            <div className="mt-1">
              Học từ {last.trainOrders} đơn, chấm trên cùng {last.testOrders} đơn kiểm tra · Sai số trung bình: {hours(last.maeBefore)} → {hours(last.maeAfter)} · Đúng khoảng ngày: {pct(last.windowRateBefore)} → {pct(last.windowRateAfter)}
            </div>
          </div>
        )}
      </div>

      {report && (
        <div className="mt-4 grid grid-cols-1 gap-5 text-xs lg:grid-cols-2">
          <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Tỷ lệ dự báo đúng theo tuyến">
            <table className="w-full text-left">
              <thead>
                <tr className="border-b border-slate-200 text-[11px] font-bold uppercase text-slate-500">
                  <th className="py-2 pr-3">Tuyến</th>
                  <th className="py-2 pr-3">Số đơn</th>
                  <th className="py-2 pr-3">Đúng</th>
                  <th className="py-2 pr-3">Sớm</th>
                  <th className="py-2 pr-3">Trễ</th>
                  <th className="py-2">Tỷ lệ đúng</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {[...report.byRoute, report.overall].map((r) => (
                  <tr key={r.routeType} className={r.routeType === 'ALL' ? 'font-bold' : ''}>
                    <td className="py-2 pr-3">{r.routeType === 'ALL' ? 'Tất cả' : ROUTE_TYPE_LABELS[r.routeType] ?? r.routeType}</td>
                    <td className="py-2 pr-3">{r.total}</td>
                    <td className="py-2 pr-3">{r.onTime}</td>
                    <td className="py-2 pr-3">{r.early}</td>
                    <td className="py-2 pr-3">{r.late}</td>
                    <td className="py-2 font-bold">{pct(r.onTimeRate)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {(report.excludedTestOrders > 0 || report.notFromModel > 0) && (
              <p className="mt-2 text-slate-600">
                Không tính: {report.excludedTestOrders} đơn thử (giao nhanh phi lý), {report.notFromModel} đơn có ngày dự kiến không do AI dự báo.
              </p>
            )}
          </div>

          <div>
            <div className="font-bold text-slate-700">Đơn giao gần đây</div>
            {report.recent.length === 0 ? (
              <p className="mt-2 text-slate-600">Chưa có đơn nào. Kết quả được ghi khi tài xế xác nhận giao thành công.</p>
            ) : (
              <ul className="mt-1 divide-y divide-slate-100">
                {report.recent.map((f) => (
                  <li key={f.trackingCode} className="flex flex-wrap items-center justify-between gap-2 py-1.5">
                    <span>
                      <span className="font-mono font-bold">{f.trackingCode}</span> · báo {formatEtaRange(f.estimatedFrom, f.estimatedTo)} · giao {formatDateTime(f.deliveredAt)}
                    </span>
                    <span className="flex gap-1">
                      {!f.plausible && <Badge tone="slate">Đơn thử</Badge>}
                      <Badge tone={OUTCOME[f.outcome].tone}>{OUTCOME[f.outcome].label}</Badge>
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
