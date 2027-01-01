import { useState } from 'react';
import { Star } from 'lucide-react';
import { extApi, fmtTime, vnd } from '../../services/extendedApi';
import type { Complaint } from '../../types/extended';
import { COMPLAINT_TYPE_LABEL } from '../../components/shop/ShopModals';
import { Alert, Badge, Card, Empty, Field, Modal, btnDanger, btnGhost, btnPrimary, errMsg, inputCls, useLoader } from '../../components/ui';
import { COMPLAINT_STATUS } from '../ShopFinancePage';
import { RatingDetail } from '../../components/RatingDetail';

/** UC27: Tiếp nhận & xử lý khiếu nại, duyệt bồi thường (trong hạn mức chính sách). */
export function ComplaintsSection() {
  const [status, setStatus] = useState('');
  const { data, error, reload } = useLoader(() => extApi.allComplaints(status || undefined), [status]);
  const [resolving, setResolving] = useState<Complaint | null>(null);
  const [approved, setApproved] = useState(true);
  const [amount, setAmount] = useState('0');
  const [note, setNote] = useState('');
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);

  const review = async (c: Complaint) => {
    try {
      await extApi.reviewComplaint(c.complaintCode);
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const openResolve = (c: Complaint) => {
    setResolving(c);
    setApproved(true);
    setAmount(String(Math.min(c.requestedAmount || c.maxCompensation, c.maxCompensation)));
    setNote('');
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!resolving) return;
    try {
      await extApi.resolveComplaint(resolving.complaintCode, { approved, compensationAmount: approved ? Number(amount) : undefined, note: note || undefined });
      setMsg({ kind: 'success', text: `Đã xử lý ${resolving.complaintCode}. Shop được thông báo qua in-app + email.` });
      setResolving(null);
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      <Card
        title="Khiếu nại & bồi thường"
        actions={
          <select aria-label="Lọc khiếu nại" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs">
            <option value="">Tất cả</option>
            {Object.entries(COMPLAINT_STATUS).map(([k, [label]]) => <option key={k} value={k}>{label}</option>)}
          </select>
        }
      >
        {error && <Alert kind="error">{error}</Alert>}
        {data && data.length === 0 && <Empty>Không có khiếu nại nào.</Empty>}
        <div className="space-y-2">
          {data?.map((c) => (
            <div key={c.complaintCode} className="rounded-xl border border-slate-200 p-3 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="font-mono font-bold">{c.complaintCode} · {c.trackingCode} · {c.customerCode}</div>
                <div className="flex items-center gap-2">
                  <Badge tone={COMPLAINT_STATUS[c.status]?.[1]}>{COMPLAINT_STATUS[c.status]?.[0]}</Badge>
                  {c.status === 'OPEN' && <button className={btnGhost} onClick={() => review(c)}>Tiếp nhận</button>}
                  {(c.status === 'OPEN' || c.status === 'IN_REVIEW') && <button className={btnPrimary} onClick={() => openResolve(c)}>Xử lý</button>}
                </div>
              </div>
              <div className="mt-1 font-semibold">{COMPLAINT_TYPE_LABEL[c.complaintType]} · yêu cầu {vnd(c.requestedAmount)} · hạn mức {vnd(c.maxCompensation)}</div>
              <div className="text-slate-600">{c.description}</div>
              {c.resolutionNote && <div className="mt-1 text-slate-500">→ {c.resolutionNote}{c.compensationAmount ? ` (bồi thường ${vnd(c.compensationAmount)})` : ''} · {c.handledBy}</div>}
              <div className="text-[10px] text-slate-500">{fmtTime(c.createdAt)}</div>
            </div>
          ))}
        </div>
      </Card>
      {resolving && (
        <Modal title={`Xử lý ${resolving.complaintCode}`} onClose={() => setResolving(null)}>
          <form onSubmit={submit} className="space-y-3 text-sm">
            <div className="flex gap-2">
              <button type="button" onClick={() => setApproved(true)} className={approved ? btnPrimary : btnGhost}>Chấp nhận bồi thường</button>
              <button type="button" onClick={() => setApproved(false)} className={!approved ? btnDanger : btnGhost}>Từ chối</button>
            </div>
            {approved && (
              <Field label="Số tiền bồi thường (đ)" hint={`Tối đa ${vnd(resolving.maxCompensation)}; được cộng vào kỳ đối soát kế tiếp của shop`}>
                <input type="number" min={1} max={resolving.maxCompensation} required value={amount} onBlur={() => setAmount(v => v.replace(/^0+(?=\d)/, ''))} onChange={(e) => setAmount(e.target.value)} className={inputCls} />
              </Field>
            )}
            <Field label={approved ? 'Ghi chú' : 'Lý do từ chối (bắt buộc)'}>
              <textarea rows={3} required={!approved} value={note} onChange={(e) => setNote(e.target.value)} className={inputCls} />
            </Field>
            <button type="submit" className={`${btnPrimary} w-full`}>Hoàn tất xử lý</button>
          </form>
        </Modal>
      )}
    </div>
  );
}

/** UC14: Thống kê đánh giá tài xế. */
export function RatingsSection() {
  const { data, error } = useLoader(() => extApi.shipperRatings());
  const [openCode, setOpenCode] = useState<string | null>(null);
  return (
    <Card title="Đánh giá tài xế">
      {error && <Alert kind="error">{error}</Alert>}
      {data && data.length === 0 && <Empty>Chưa có đánh giá nào.</Empty>}
      <div className="grid gap-3 md:grid-cols-2">
        {data?.map((s) => (
          <div key={s.shipperCode} className="rounded-xl border border-slate-200 p-3 text-xs">
            <div className="flex items-center justify-between">
              <b className="font-mono">{s.shipperCode}</b>
              <span className="flex items-center gap-1 text-base font-black text-amber-700">{s.averageStars.toFixed(2)} <Star className="h-4 w-4 fill-amber-400" /> <span className="text-xs font-normal text-slate-500">({s.ratingCount})</span></span>
              <button type="button" className={btnGhost} onClick={() => setOpenCode(s.shipperCode)}>Xem tất cả</button>
            </div>
            <div className="mt-2 space-y-0.5">
              {[5, 4, 3, 2, 1].map((n) => {
                const count = Number(s.distribution[n] || 0);
                return (
                  <div key={n} className="flex items-center gap-2">
                    <span className="w-6">{n}★</span>
                    <div className="h-2 flex-1 rounded bg-slate-100"><div className="h-2 rounded bg-amber-400" style={{ width: `${s.ratingCount ? (count / s.ratingCount) * 100 : 0}%` }} /></div>
                    <span className="w-6 text-right">{count}</span>
                  </div>
                );
              })}
            </div>
            {s.recent.slice(0, 3).map((r) => (
              <div key={r.trackingCode} className="mt-2 border-t border-slate-100 pt-1 text-slate-600">
                <b>{r.stars}★</b> {r.comment || <i className="text-slate-500">không nhận xét</i>} <span className="text-[10px] text-slate-500">· {r.customerCode} · {r.trackingCode}</span>
              </div>
            ))}
          </div>
        ))}
      </div>
      {openCode && <RatingDetailModal shipperCode={openCode} onClose={() => setOpenCode(null)} />}
    </Card>
  );
}

function RatingDetailModal({ shipperCode, onClose }: { shipperCode: string; onClose: () => void }) {
  const { data, error } = useLoader(() => extApi.shipperRatingDetail(shipperCode), [shipperCode]);
  return (
    <Modal title={`Đánh giá của tài xế ${shipperCode}`} onClose={onClose} wide>
      {error && <Alert kind="error">{error}</Alert>}
      {!data && !error && <Empty>Đang tải…</Empty>}
      {data && <RatingDetail summary={data} />}
    </Modal>
  );
}
