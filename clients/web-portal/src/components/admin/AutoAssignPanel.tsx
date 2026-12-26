import { useEffect, useState } from 'react';
import { Sparkles, Wand2, X } from 'lucide-react';
import { extApi } from '../../services/extendedApi';
import type { AutoAssignResult, AutoAssignSettings } from '../../types/extended';
import { Alert, Badge, btnGhost, btnPrimary, errMsg } from '../ui';

/**
 * UC26 (mở rộng): Admin xem gợi ý rồi bấm "Tự động gán" cho các đơn CREATED.
 * Admin vẫn là người thực hiện UC26; chế độ gán tự động hoàn toàn khi có đơn mới là tùy chọn, mặc định tắt.
 */
export function AutoAssignPanel({
  hubFilter,
  pendingCount,
  onAssigned,
}: {
  hubFilter: string;
  pendingCount: number;
  onAssigned: () => Promise<void> | void;
}) {
  const [settings, setSettings] = useState<AutoAssignSettings | null>(null);
  const [preview, setPreview] = useState<AutoAssignResult | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const hubCode = hubFilter !== 'ALL' ? hubFilter : undefined;

  useEffect(() => {
    extApi.autoAssignSettings().then(setSettings).catch((e) => setError(errMsg(e, 'Không tải được cấu hình tự động gán')));
  }, []);

  // Đổi bộ lọc bưu cục thì gợi ý cũ không còn đúng phạm vi
  useEffect(() => setPreview(null), [hubFilter]);

  const run = async (fn: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await fn();
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  const loadPreview = () => run(async () => setPreview(await extApi.previewAutoAssign({ hubCode })));

  const confirmAssign = () =>
    run(async () => {
      const codes = preview?.items.filter((i) => i.shipperCode).map((i) => i.trackingCode) ?? [];
      const result = await extApi.runAutoAssign({ hubCode, trackingCodes: codes });
      setPreview(null);
      const failed = result.items.filter((i) => i.shipperCode && !i.assigned);
      setSuccess(
        `Đã tự động gán ${result.assigned ?? 0}/${codes.length} đơn` +
          (failed.length ? `; ${failed.length} đơn lỗi: ${failed.map((f) => `${f.trackingCode} (${f.error})`).join(', ')}` : ''),
      );
      await onAssigned();
    });

  const toggleAuto = () =>
    run(async () => {
      if (!settings) return;
      const turningOn = !settings.enabled;
      if (
        turningOn &&
        !window.confirm(
          'Bật tự động gán: mọi đơn mới sẽ được gán ngay cho tài xế ONLINE cùng bưu cục (ít đơn nhất, gần nhất), ' +
            'và các đơn đang chờ cũng được gán luôn. Admin sẽ không còn thấy đơn ở trạng thái "Chờ điều phối". Tiếp tục?',
        )
      ) {
        return;
      }
      const next = await extApi.updateAutoAssignSettings({ enabled: turningOn });
      setSettings(next);
      setPreview(null);
      setSuccess(
        turningOn
          ? `Đã BẬT tự động gán đơn mới${next.assignedNow ? `, vừa gán ${next.assignedNow} đơn đang chờ` : ''}.`
          : 'Đã TẮT tự động gán. Đơn mới sẽ chờ Admin điều phối như bình thường.',
      );
      if (turningOn) await onAssigned();
    });

  const saveMax = (value: number) =>
    run(async () => {
      setSettings(await extApi.updateAutoAssignSettings({ maxActiveOrders: value }));
      setPreview(null);
    });

  return (
    <div className="mt-6 rounded-2xl border border-violet-200 bg-violet-50/40 p-5 shadow-sm">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
        <div>
          <h2 className="flex items-center gap-2 text-sm font-bold text-slate-900">
            <Sparkles className="h-4 w-4 text-violet-600" /> Điều phối tự động
          </h2>
          <p className="mt-1 text-xs text-slate-600">
            Gợi ý tài xế <b>ONLINE cùng bưu cục</b>, đang giữ <b>ít đơn nhất</b>, bằng nhau thì chọn người <b>gần điểm lấy hàng nhất</b>.
            Không gán chéo bưu cục.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <label className="flex items-center gap-1.5 font-semibold text-slate-600">
            Tối đa
            <select
              value={settings?.maxActiveOrders ?? 20}
              disabled={!settings || busy}
              onChange={(e) => saveMax(Number(e.target.value))}
              className="rounded-lg border border-slate-200 px-2 py-1"
            >
              {[5, 10, 15, 20, 30, 50].map((n) => (
                <option key={n} value={n}>{n}</option>
              ))}
            </select>
            đơn/tài xế
          </label>
          <button
            onClick={toggleAuto}
            disabled={!settings || busy}
            className={`rounded-xl px-3 py-2 font-bold ${
              settings?.enabled ? 'bg-emerald-700 text-white hover:bg-emerald-800' : 'border border-slate-300 bg-white text-slate-700 hover:bg-slate-50'
            }`}
            title="Gán ngay khi Shop tạo đơn"
          >
            Tự động khi có đơn mới: {settings?.enabled ? 'BẬT' : 'TẮT'}
          </button>
          <button onClick={loadPreview} disabled={busy || pendingCount === 0} className={btnPrimary}>
            <Wand2 className="h-4 w-4" /> Gợi ý gán {hubCode ? `(${hubCode})` : ''} · {pendingCount} đơn chờ
          </button>
        </div>
      </div>

      {settings?.enabled && (
        <div className="mt-3 text-xs font-semibold text-emerald-700">
          Đang bật: đơn mới được gán ngay khi tạo (đổi bởi {settings.updatedBy || '—'}). Đơn không tìm được tài xế vẫn nằm ở "Chờ điều phối".
        </div>
      )}
      {error && <div className="mt-3"><Alert kind="error" onClose={() => setError(null)}>{error}</Alert></div>}
      {success && <div className="mt-3"><Alert kind="success" onClose={() => setSuccess(null)}>{success}</Alert></div>}

      {preview && (
        <div className="mt-4 rounded-xl border border-slate-200 bg-white p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="text-xs font-semibold text-slate-700">
              {preview.totalOrders} đơn chờ · <span className="text-emerald-700">{preview.assignable} gán được</span>
              {preview.unassignable > 0 && <span className="text-rose-600"> · {preview.unassignable} chưa có tài xế phù hợp</span>}
            </div>
            <div className="flex gap-2">
              <button onClick={() => setPreview(null)} className={btnGhost}>
                <X className="h-4 w-4" /> Bỏ qua
              </button>
              <button onClick={confirmAssign} disabled={busy || preview.assignable === 0} className={btnPrimary}>
                Xác nhận gán {preview.assignable} đơn
              </button>
            </div>
          </div>
          <div tabIndex={0} role="region" aria-label="Gợi ý gán đơn" className="mt-3 max-h-72 overflow-y-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-slate-200 text-[11px] font-bold uppercase text-slate-500">
                  <th className="py-2 pr-3">Mã vận đơn</th>
                  <th className="py-2 pr-3">Bưu cục</th>
                  <th className="py-2 pr-3">Tài xế đề xuất</th>
                  <th className="py-2">Lý do</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {preview.items.map((i) => (
                  <tr key={i.trackingCode}>
                    <td className="py-2 pr-3 font-mono font-bold">{i.trackingCode}</td>
                    <td className="py-2 pr-3">{i.hubCode}</td>
                    <td className="py-2 pr-3">
                      {i.shipperCode ? (
                        <span className="font-semibold text-slate-800">{i.shipperCode} · {i.shipperName}</span>
                      ) : (
                        <Badge tone="red">Không gán được</Badge>
                      )}
                    </td>
                    <td className="py-2 text-slate-600">{i.reason}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
