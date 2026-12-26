import { useState } from 'react';
import { extApi, fmtTime, vnd } from '../../services/extendedApi';
import type { CodRemittance } from '../../types/extended';
import { Alert, Badge, Card, Empty, Field, Modal, Stat, btnDanger, btnPrimary, errMsg, inputCls, useLoader } from '../../components/ui';

const TONE: Record<string, string> = { SUBMITTED: 'amber', CONFIRMED: 'green', REJECTED: 'red' };
const LABEL: Record<string, string> = { SUBMITTED: 'Chờ xác nhận', CONFIRMED: 'Đã nhận tiền', REJECTED: 'Từ chối' };

/** UC22: Bưu cục xác nhận tiền COD shipper nộp về (đối chiếu số tiền thực nhận). */
export function CodSection() {
  const [status, setStatus] = useState('SUBMITTED');
  const { data, error, reload } = useLoader(() => extApi.remittances(status || undefined), [status]);
  const [action, setAction] = useState<{ kind: 'confirm' | 'reject'; r: CodRemittance } | null>(null);
  const [amount, setAmount] = useState(0);
  const [note, setNote] = useState('');
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);

  const open = (kind: 'confirm' | 'reject', r: CodRemittance) => {
    setAction({ kind, r });
    setAmount(r.amount);
    setNote('');
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!action) return;
    try {
      if (action.kind === 'confirm') await extApi.confirmRemittance(action.r.remittanceCode, amount, note || undefined);
      else await extApi.rejectRemittance(action.r.remittanceCode, note);
      setMsg({ kind: 'success', text: `${action.kind === 'confirm' ? 'Đã xác nhận' : 'Đã từ chối'} phiếu ${action.r.remittanceCode}` });
      setAction(null);
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <Stat label="Tiền COD chờ xác nhận" value={vnd(data?.pendingAmount)} tone="orange" />
        <Stat label="Số phiếu đang lọc" value={data?.remittances.length ?? 0} />
      </div>
      <Card
        title="Phiếu nộp tiền COD của tài xế"
        actions={
          <select aria-label="Lọc phiếu nộp COD" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs">
            <option value="">Tất cả</option>
            <option value="SUBMITTED">Chờ xác nhận</option>
            <option value="CONFIRMED">Đã nhận</option>
            <option value="REJECTED">Từ chối</option>
          </select>
        }
      >
        {error && <Alert kind="error">{error}</Alert>}
        {data && data.remittances.length === 0 && <Empty>Không có phiếu nào.</Empty>}
        <div className="space-y-2">
          {data?.remittances.map((r) => (
            <div key={r.remittanceCode} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 p-3 text-xs">
              <div>
                <div className="font-mono font-bold">{r.remittanceCode} <Badge tone={TONE[r.status]}>{LABEL[r.status]}</Badge></div>
                <div className="text-slate-600">{r.shipperName} ({r.shipperCode}) · {r.hubCode} · {r.orderCount} đơn · nộp {fmtTime(r.submittedAt)}</div>
                <div className="text-[11px] text-slate-400">{r.trackingCodes.join(', ')}</div>
                {r.note && <div className="text-[11px] text-slate-500">Ghi chú: {r.note}</div>}
                {r.reviewNote && <div className="text-[11px] text-slate-500">Duyệt bởi {r.reviewedBy}: {r.reviewNote}</div>}
              </div>
              <div className="flex items-center gap-2">
                <span className="text-base font-black text-spx-orange">{vnd(r.amount)}</span>
                {r.status === 'SUBMITTED' && (
                  <>
                    <button className={btnPrimary} onClick={() => open('confirm', r)}>Xác nhận</button>
                    <button className={btnDanger} onClick={() => open('reject', r)}>Từ chối</button>
                  </>
                )}
              </div>
            </div>
          ))}
        </div>
      </Card>
      {action && (
        <Modal title={`${action.kind === 'confirm' ? 'Xác nhận nhận tiền' : 'Từ chối phiếu'} ${action.r.remittanceCode}`} onClose={() => setAction(null)}>
          <form onSubmit={submit} className="space-y-3 text-sm">
            {action.kind === 'confirm' && (
              <Field label="Số tiền thực nhận (đ)" hint={`Phiếu khai báo ${vnd(action.r.amount)} — phải khớp chính xác`}>
                <input type="number" required min={0} value={amount} onChange={(e) => setAmount(Number(e.target.value))} className={inputCls} />
              </Field>
            )}
            <Field label={action.kind === 'reject' ? 'Lý do từ chối (bắt buộc)' : 'Ghi chú'}>
              <textarea rows={3} required={action.kind === 'reject'} value={note} onChange={(e) => setNote(e.target.value)} className={inputCls} />
            </Field>
            <button type="submit" className={`${action.kind === 'confirm' ? btnPrimary : btnDanger} w-full`}>
              {action.kind === 'confirm' ? 'Xác nhận đã nhận tiền' : 'Từ chối phiếu'}
            </button>
          </form>
        </Modal>
      )}
    </div>
  );
}
