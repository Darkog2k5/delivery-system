import { useState } from 'react';
import { MessageSquareWarning, Star } from 'lucide-react';
import { extApi, vnd } from '../../services/extendedApi';
import type { OrderItem } from '../../types/api';
import type { ComplaintType } from '../../types/extended';
import { Alert, Field, Modal, btnPrimary, errMsg, inputCls } from '../ui';

export const COMPLAINT_TYPE_LABEL: Record<ComplaintType, string> = {
  LOST: 'Thất lạc hàng',
  DAMAGED: 'Hàng hư hỏng / bể vỡ',
  LATE: 'Giao trễ',
  COD_ISSUE: 'Sai lệch tiền COD',
  OTHER: 'Khác',
};

/** UC14: Shop đánh giá tài xế sau khi đơn giao thành công (1 lần / đơn). */
export function RatingModal({ order, onClose, onDone }: { order: OrderItem; onClose: () => void; onDone: (msg: string) => void }) {
  const [stars, setStars] = useState(5);
  const [hover, setHover] = useState(0);
  const [comment, setComment] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (stars <= 2 && comment.trim().length < 5) {
      setError('Vui lòng cho biết lý do khi đánh giá từ 2 sao trở xuống');
      return;
    }
    setBusy(true);
    try {
      await extApi.rateShipper(order.trackingCode, stars, comment.trim() || undefined);
      onDone(`Cảm ơn bạn đã đánh giá ${stars}★ cho tài xế ${order.assignedShipperCode} (đơn ${order.trackingCode})`);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal title={`Đánh giá tài xế — ${order.trackingCode}`} onClose={onClose}>
      <form onSubmit={submit} className="space-y-3 text-sm">
        <div className="text-xs text-slate-600">Tài xế: <b>{order.assignedShipperCode}</b> · giao đến {order.receiverName}</div>
        <div className="flex justify-center gap-1" onMouseLeave={() => setHover(0)}>
          {[1, 2, 3, 4, 5].map((n) => (
            <button key={n} type="button" onClick={() => setStars(n)} onMouseEnter={() => setHover(n)} aria-label={`${n} sao`}>
              <Star className={`h-8 w-8 ${(hover || stars) >= n ? 'fill-amber-400 text-amber-400' : 'text-slate-300'}`} />
            </button>
          ))}
        </div>
        <Field label="Nhận xét (tùy chọn, bắt buộc nếu ≤ 2 sao)">
          <textarea rows={3} maxLength={500} value={comment} onChange={(e) => setComment(e.target.value)} className={inputCls} />
        </Field>
        {error && <Alert kind="error">{error}</Alert>}
        <button type="submit" disabled={busy} className={`${btnPrimary} w-full`}>Gửi đánh giá</button>
      </form>
    </Modal>
  );
}

/** UC13: Shop gửi khiếu nại / yêu cầu bồi thường cho một vận đơn. */
export function ComplaintModal({ order, onClose, onDone }: { order: OrderItem; onClose: () => void; onDone: (msg: string) => void }) {
  const [type, setType] = useState<ComplaintType>(order.orderStatus === 'DELIVERED' ? 'DAMAGED' : 'LATE');
  const [description, setDescription] = useState('');
  const [amount, setAmount] = useState('0');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const cap =
    type === 'LOST' || type === 'DAMAGED'
      ? 'giá trị khai báo (COD) + cước'
      : type === 'COD_ISSUE'
        ? `số tiền COD (${vnd(order.codAmount)})`
        : `cước vận chuyển (${vnd(order.shippingFee)})`;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const c = await extApi.createComplaint({
        trackingCode: order.trackingCode,
        complaintType: type,
        description: description.trim(),
        requestedAmount: Number(amount) || undefined,
      });
      onDone(`Đã gửi khiếu nại ${c.complaintCode}. Bộ phận CSKH sẽ phản hồi qua thông báo & email.`);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal title={`Khiếu nại vận đơn ${order.trackingCode}`} onClose={onClose}>
      <form onSubmit={submit} className="space-y-3 text-sm">
        <Field label="Loại khiếu nại">
          <select value={type} onChange={(e) => setType(e.target.value as ComplaintType)} className={inputCls}>
            {(Object.keys(COMPLAINT_TYPE_LABEL) as ComplaintType[]).map((k) => (
              <option key={k} value={k}>{COMPLAINT_TYPE_LABEL[k]}</option>
            ))}
          </select>
        </Field>
        <Field label="Mô tả chi tiết (10–1000 ký tự)">
          <textarea rows={4} required minLength={10} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} className={inputCls} />
        </Field>
        <Field label="Số tiền yêu cầu bồi thường (đ)" hint={`Tối đa theo chính sách: ${cap}`}>
          <input type="number" min={0} step={1000} value={amount} onBlur={() => setAmount(v => v.replace(/^0+(?=\d)/, ''))} onChange={(e) => setAmount(e.target.value)} className={inputCls} />
        </Field>
        {error && <Alert kind="error">{error}</Alert>}
        <button type="submit" disabled={busy} className={`${btnPrimary} w-full`}>
          <MessageSquareWarning className="h-4 w-4" /> Gửi khiếu nại
        </button>
      </form>
    </Modal>
  );
}
