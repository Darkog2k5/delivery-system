import { useEffect, useState } from 'react';
import { Play } from 'lucide-react';
import { extApi, fmtTime, vnd } from '../../services/extendedApi';
import type { FeeConfigInput } from '../../types/extended';
import { Alert, Badge, Card, Empty, Field, Stat, btnGhost, btnPrimary, errMsg, inputCls, useLoader } from '../../components/ui';

const isoDay = (d: Date) => d.toISOString().slice(0, 10);

/** UC28: Cấu hình bảng giá cước (có phiên bản) + báo cáo vận hành/doanh thu. */
export function FeeReportSection() {
  const current = useLoader(() => extApi.feeConfig());
  const history = useLoader(() => extApi.feeHistory());
  const [form, setForm] = useState<FeeConfigInput | null>(null);
  const [from, setFrom] = useState(isoDay(new Date(Date.now() - 29 * 86400000)));
  const [to, setTo] = useState(isoDay(new Date()));
  const report = useLoader(() => extApi.report(from, to), [from, to]);
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);

  useEffect(() => {
    if (current.data) {
      const { version: _v, createdAt: _c, createdBy: _b, ...rest } = current.data;
      setForm({ ...rest, note: '' });
    }
  }, [current.data]);

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!form) return;
    try {
      const saved = await extApi.updateFeeConfig(form);
      setMsg({ kind: 'success', text: `Đã áp dụng bảng giá phiên bản v${saved.version}. Đơn tạo mới sẽ tính theo bảng giá này.` });
      current.reload();
      history.reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const num = (k: keyof FeeConfigInput) => (e: React.ChangeEvent<HTMLInputElement>) => form && setForm({ ...form, [k]: Number(e.target.value) });
  const r = report.data;
  const maxDaily = Math.max(1, ...(r?.daily.map((d) => d.orders) || [1]));

  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      <div className="grid gap-5 lg:grid-cols-2">
        <Card title={`Bảng giá cước hiện hành ${current.data ? `(v${current.data.version})` : ''}`}>
          {form && (
            <form onSubmit={save} className="grid grid-cols-2 gap-3 text-sm">
              <Field label="Cước cơ bản (đ)"><input type="number" min={0} value={form.baseFee} onChange={num('baseFee')} className={inputCls} /></Field>
              <Field label="Km cơ bản"><input type="number" step="0.1" min={0} value={form.baseDistanceKm} onChange={num('baseDistanceKm')} className={inputCls} /></Field>
              <Field label="Phụ phí mỗi km tiếp theo (đ)"><input type="number" min={0} value={form.distanceStepFee} onChange={num('distanceStepFee')} className={inputCls} /></Field>
              <Field label="KL cơ bản (g)"><input type="number" min={0} value={form.baseWeightGram} onChange={num('baseWeightGram')} className={inputCls} /></Field>
              <Field label="Bước KL (g)"><input type="number" min={1} value={form.weightStepGram} onChange={num('weightStepGram')} className={inputCls} /></Field>
              <Field label="Phí mỗi bước KL (đ)"><input type="number" min={0} value={form.weightStepFee} onChange={num('weightStepFee')} className={inputCls} /></Field>
              <Field label="Hệ số quy đổi thể tích (cm³/g)"><input type="number" step="0.1" min={1} value={form.volumetricDivisor} onChange={num('volumetricDivisor')} className={inputCls} /></Field>
              <Field label="Phụ phí cao điểm (%)"><input type="number" step="0.5" min={0} max={100} value={form.surchargePercent} onChange={num('surchargePercent')} className={inputCls} /></Field>
              <div className="col-span-2"><Field label="Lý do thay đổi (bắt buộc)"><input required value={form.note} onChange={(e) => setForm({ ...form, note: e.target.value })} className={inputCls} /></Field></div>
              <button type="submit" className={`${btnPrimary} col-span-2`}>Áp dụng phiên bản mới</button>
            </form>
          )}
        </Card>
        <Card title="Lịch sử phiên bản bảng giá">
          <div tabIndex={0} role="region" aria-label="Lịch sử bảng giá" className="max-h-[420px] space-y-2 overflow-y-auto text-xs">
            {history.data?.map((h) => (
              <div key={h.version} className="rounded-xl border border-slate-200 p-2.5">
                <div className="flex justify-between"><b>v{h.version}</b><span className="text-slate-500">{fmtTime(h.createdAt)} · {h.createdBy}</span></div>
                <div className="text-slate-600">
                  {vnd(h.baseFee)}/{h.baseDistanceKm}km · +{vnd(h.distanceStepFee)}/km · {h.baseWeightGram}g +{vnd(h.weightStepFee)}/{h.weightStepGram}g · ÷{h.volumetricDivisor} · phụ phí {h.surchargePercent}%
                </div>
                {h.note && <div className="text-slate-500">“{h.note}”</div>}
              </div>
            ))}
          </div>
        </Card>
      </div>

      <Card
        title="Báo cáo vận hành & doanh thu"
        actions={
          <>
            <input type="date" aria-label="Từ ngày" value={from} onChange={(e) => setFrom(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs" />
            <span className="text-xs">→</span>
            <input type="date" aria-label="Đến ngày" value={to} onChange={(e) => setTo(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs" />
          </>
        }
      >
        {report.error && <Alert kind="error">{report.error}</Alert>}
        {r && (
          <div className="space-y-4">
            <div className="grid grid-cols-2 gap-3 md:grid-cols-4 lg:grid-cols-6">
              <Stat label="Tổng đơn" value={r.totalOrders} />
              <Stat label="Tỷ lệ giao thành công" value={`${r.successRate}%`} tone="green" />
              <Stat label="Tỷ lệ hủy" value={`${r.cancelRate}%`} tone="red" />
              <Stat label="Doanh thu cước" value={vnd(r.revenue)} tone="orange" hint={`TT online ${vnd(r.onlinePaidRevenue)}`} />
              <Stat label="Cước TB/đơn" value={vnd(r.averageFee)} hint={`COD ${vnd(r.totalCodAmount)}`} />
              <Stat label="Đánh giá TB" value={`${r.averageRating}★`} hint={`${r.ratingCount} lượt · ${r.complaints.open}/${r.complaints.total} khiếu nại mở`} />
            </div>
            <div>
              <div className="mb-1 text-xs font-bold text-slate-700">Số đơn theo ngày</div>
              <div className="flex h-32 items-end gap-0.5">
                {r.daily.map((d) => (
                  <div key={d.date} className="flex-1" title={`${d.date}: ${d.orders} đơn · ${d.delivered} giao · ${vnd(d.revenue)}`}>
                    <div className="rounded-t bg-spx-orange/80 hover:bg-spx-orange" style={{ height: `${Math.max(2, (d.orders / maxDaily) * 120)}px` }} />
                  </div>
                ))}
              </div>
              <div className="flex justify-between text-[10px] text-slate-500"><span>{r.from}</span><span>{r.to}</span></div>
            </div>
            <div className="grid gap-4 md:grid-cols-3">
              <div>
                <div className="mb-1 text-xs font-bold text-slate-700">Theo trạng thái</div>
                {Object.entries(r.byStatus).map(([k, v]) => <div key={k} className="flex justify-between text-xs"><span>{k}</span><b>{v}</b></div>)}
              </div>
              <div>
                <div className="mb-1 text-xs font-bold text-slate-700">Top shop</div>
                {r.topShops.map((s) => <div key={s.customerCode} className="flex justify-between text-xs"><span>{s.customerName || s.customerCode}</span><b>{s.orders} đơn · {vnd(s.revenue)}</b></div>)}
              </div>
              <div>
                <div className="mb-1 text-xs font-bold text-slate-700">Theo bưu cục</div>
                {r.byHub.map((h) => <div key={h.hubCode} className="flex justify-between text-xs"><span>{h.hubCode}</span><b>{h.orders} đơn · {vnd(h.revenue)}</b></div>)}
              </div>
            </div>
          </div>
        )}
      </Card>
    </div>
  );
}

/** UC29: Đối soát COD với shop — bảng tổng hợp + chạy đối soát thủ công (ngoài lịch tự động). */
export function SettlementSection() {
  const { data, error, reload } = useLoader(() => extApi.reconciliation());
  const [shop, setShop] = useState('');
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const run = async () => {
    setBusy(true);
    try {
      const list = await extApi.runSettlement(shop.trim() || undefined);
      setMsg({ kind: 'success', text: list.length ? `Đã tạo ${list.length} kỳ đối soát: ${list.map((s) => `${s.settlementCode} (${vnd(s.netAmount)})`).join(', ')}` : 'Không có đơn nào đủ điều kiện đối soát.' });
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    } finally {
      setBusy(false);
    }
  };

  const LABEL: Record<string, string> = { PENDING: 'Chờ giao', COLLECTED: 'Shipper giữ', REMITTED: 'Đã về bưu cục', SETTLED: 'Đã trả shop' };
  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      {error && <Alert kind="error">{error}</Alert>}
      {data && (
        <>
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            {Object.entries(data.codAmountByStatus).map(([k, v]) => (
              <Stat key={k} label={LABEL[k] || k} value={vnd(v)} hint={`${data.codCountByStatus[k]} đơn`} tone={k === 'COLLECTED' ? 'orange' : k === 'SETTLED' ? 'green' : 'slate'} />
            ))}
          </div>
          <Card
            title="Chạy đối soát"
            actions={
              <>
                <input aria-label="Mã shop cần đối soát" value={shop} onChange={(e) => setShop(e.target.value)} placeholder="Mã shop (để trống = tất cả)" className="rounded-lg border border-slate-200 px-2 py-1 text-xs" />
                <button className={btnPrimary} onClick={run} disabled={busy}><Play className="h-4 w-4" /> Chạy ngay</button>
              </>
            }
          >
            <div className="text-xs text-slate-600">
              {data.readyForSettlementOrders} đơn của {data.readyForSettlementShops} shop đủ điều kiện (đã giao, COD đã nộp về bưu cục). Hệ thống cũng tự chạy theo lịch hằng ngày.
            </div>
            {data.mismatchedOrders.length > 0 && (
              <div className="mt-2"><Alert kind="error">Cảnh báo lệch trạng thái tiền/vận đơn: {data.mismatchedOrders.join(', ')}</Alert></div>
            )}
          </Card>
          <Card title="Các kỳ đối soát gần đây" actions={<button className={btnGhost} onClick={reload}>Làm mới</button>}>
            {data.settlements.length === 0 ? (
              <Empty>Chưa có kỳ đối soát.</Empty>
            ) : (
              <table className="w-full text-left text-xs">
                <thead className="text-[11px] uppercase text-slate-500"><tr><th className="py-2">Mã kỳ</th><th>Shop</th><th>Đơn</th><th>COD</th><th>Cước</th><th>Bồi thường</th><th>Thực trả</th><th>TT</th><th>Nguồn</th><th>Lúc</th></tr></thead>
                <tbody className="divide-y divide-slate-100">
                  {data.settlements.map((s) => (
                    <tr key={s.settlementCode}>
                      <td className="py-1.5 font-mono font-bold">{s.settlementCode}</td>
                      <td>{s.customerCode}</td>
                      <td>{s.orderCount}</td>
                      <td>{vnd(s.totalCod)}</td>
                      <td>-{vnd(s.totalShippingFee)}</td>
                      <td>+{vnd(s.totalCompensation)}</td>
                      <td className="font-bold">{vnd(s.netAmount)}</td>
                      <td><Badge tone={s.status === 'TRANSFERRED' ? 'green' : s.status === 'SHOP_DEBT' ? 'red' : 'slate'}>{s.status}</Badge></td>
                      <td>{s.triggeredBy}</td>
                      <td>{fmtTime(s.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>
        </>
      )}
    </div>
  );
}
