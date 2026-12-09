import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { CreditCard, Loader2, ShieldCheck, XCircle } from 'lucide-react';
import { extApi, fmtTime, vnd } from '../services/extendedApi';
import type { PaymentStatus, SandboxSession, SandboxSignedParams } from '../types/extended';
import { Alert, Field, btnGhost, btnPrimary, errMsg, inputCls } from '../components/ui';

/**
 * UC30: Cổng thanh toán Sandbox (mô phỏng cổng ATM nội địa).
 * Tham số trên URL được ký HMAC-SHA512 bởi Order Service; trang này không cần đăng nhập.
 */
export function PaymentSandboxPage() {
  const [params] = useSearchParams();
  const signed = useMemo<SandboxSignedParams | null>(() => {
    const txnRef = params.get('txnRef');
    const amount = Number(params.get('amount'));
    const expire = Number(params.get('expire'));
    const secureHash = params.get('secureHash');
    return txnRef && secureHash && amount && expire ? { txnRef, amount, expire, secureHash } : null;
  }, [params]);

  const [session, setSession] = useState<SandboxSession | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<PaymentStatus | null>(null);
  const [busy, setBusy] = useState(false);
  const [card, setCard] = useState({ cardNumber: '', cardHolder: '', issueDate: '', otp: '' });
  const [step, setStep] = useState<'card' | 'otp'>('card');

  useEffect(() => {
    if (!signed) {
      setError('Liên kết thanh toán không hợp lệ hoặc thiếu chữ ký');
      return;
    }
    extApi.sandboxSession(signed).then(setSession).catch((err) => setError(errMsg(err)));
  }, [signed]);

  const pay = async () => {
    if (!signed) return;
    setBusy(true);
    setError(null);
    try {
      setResult(await extApi.sandboxPay({ ...signed, ...card, cardNumber: card.cardNumber.replace(/\s/g, '') }));
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  const cancel = async () => {
    if (!signed) return;
    setBusy(true);
    try {
      setResult(await extApi.sandboxCancel(signed));
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  const backToShop = () => {
    if (!result) return;
    // returnUrl do backend ký sẵn; chỉ dùng phần path+query để luôn quay về đúng origin của web
    try {
      const u = new URL(result.returnUrl);
      window.location.href = `${u.pathname}${u.search}`;
    } catch {
      window.location.href = '/shop';
    }
  };

  return (
    <div className="mx-auto max-w-lg px-4 py-10">
      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-lg">
        <div className="flex items-center justify-between bg-sky-700 px-5 py-4 text-white">
          <div className="flex items-center gap-2 font-bold"><CreditCard className="h-5 w-5" /> {session?.provider || 'SPX Sandbox Pay'}</div>
          <span className="rounded-full bg-white/20 px-2 py-0.5 text-[11px] font-bold">MÔI TRƯỜNG THỬ NGHIỆM</span>
        </div>
        <div className="space-y-4 p-5 text-sm">
          {error && <Alert kind="error">{error}</Alert>}
          {session && (
            <div className="rounded-xl bg-slate-50 p-4">
              <div className="flex justify-between text-xs text-slate-500"><span>Đơn vị chấp nhận</span><b className="text-slate-800">{session.merchant}</b></div>
              <div className="flex justify-between text-xs text-slate-500"><span>Mã giao dịch</span><b className="font-mono text-slate-800">{session.txnRef}</b></div>
              <div className="flex justify-between text-xs text-slate-500"><span>Nội dung</span><b className="text-slate-800">Cước vận đơn {session.trackingCode}</b></div>
              <div className="flex justify-between text-xs text-slate-500"><span>Hết hạn</span><b className="text-slate-800">{fmtTime(session.expiresAt)}</b></div>
              <div className="mt-2 flex items-end justify-between border-t border-slate-200 pt-2"><span className="text-xs text-slate-500">Số tiền</span><span className="text-2xl font-black text-sky-700">{vnd(session.amount)}</span></div>
            </div>
          )}

          {result ? (
            <div className="space-y-3 text-center">
              {result.status === 'SUCCESS' ? (
                <ShieldCheck className="mx-auto h-12 w-12 text-emerald-500" />
              ) : (
                <XCircle className="mx-auto h-12 w-12 text-rose-500" />
              )}
              <div className="text-base font-bold">{result.status === 'SUCCESS' ? 'Giao dịch thành công' : 'Giao dịch không thành công'}</div>
              <div className="text-xs text-slate-600">{result.message} {result.responseCode && `(mã ${result.responseCode})`}</div>
              {result.gatewayTransactionNo && <div className="font-mono text-xs text-slate-500">Mã GD ngân hàng: {result.gatewayTransactionNo} · {result.cardMasked}</div>}
              <button className={`${btnPrimary} w-full`} onClick={backToShop}>Quay về cửa hàng</button>
            </div>
          ) : session && session.status === 'PENDING' ? (
            <>
              {step === 'card' ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    setStep('otp');
                  }}
                  className="space-y-3"
                >
                  <Field label="Số thẻ ATM nội địa"><input required inputMode="numeric" value={card.cardNumber} onChange={(e) => setCard({ ...card, cardNumber: e.target.value })} className={`${inputCls} font-mono`} placeholder="9704 xxxx xxxx xxxx xxx" /></Field>
                  <Field label="Tên chủ thẻ (không dấu)"><input required value={card.cardHolder} onChange={(e) => setCard({ ...card, cardHolder: e.target.value.toUpperCase() })} className={inputCls} /></Field>
                  <Field label="Ngày phát hành (MM/YY)"><input required pattern="\d{2}/\d{2}" value={card.issueDate} onChange={(e) => setCard({ ...card, issueDate: e.target.value })} className={inputCls} placeholder="07/15" /></Field>
                  <div className="flex gap-2">
                    <button type="button" className={btnGhost} disabled={busy} onClick={cancel}>Hủy giao dịch</button>
                    <button type="submit" className={`${btnPrimary} flex-1`}>Tiếp tục</button>
                  </div>
                </form>
              ) : (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    pay();
                  }}
                  className="space-y-3"
                >
                  <Alert kind="info">Mã OTP đã được gửi tới số điện thoại đăng ký của thẻ (môi trường thử nghiệm: dùng OTP trong bảng thẻ test).</Alert>
                  <Field label="Mã OTP"><input required inputMode="numeric" maxLength={6} value={card.otp} onChange={(e) => setCard({ ...card, otp: e.target.value })} className={`${inputCls} text-center font-mono text-lg tracking-[0.5em]`} /></Field>
                  <div className="flex gap-2">
                    <button type="button" className={btnGhost} onClick={() => setStep('card')}>Quay lại</button>
                    <button type="submit" disabled={busy} className={`${btnPrimary} flex-1`}>{busy && <Loader2 className="h-4 w-4 animate-spin" />} Xác nhận thanh toán</button>
                  </div>
                </form>
              )}
              <div className="rounded-xl border border-dashed border-slate-300 p-3 text-[11px] text-slate-600">
                <b>Thẻ thử nghiệm:</b>
                {session.testCards.map((c) => (
                  <button
                    key={c.cardNumber}
                    type="button"
                    onClick={() => setCard({ cardNumber: c.cardNumber, cardHolder: c.cardHolder, issueDate: c.issueDate, otp: '' })}
                    className="mt-1 block w-full rounded-lg px-2 py-1 text-left font-mono hover:bg-slate-100"
                  >
                    {c.cardNumber} · {c.cardHolder} · {c.issueDate} · OTP {c.otp} → {c.result}
                  </button>
                ))}
              </div>
            </>
          ) : session ? (
            <Alert kind="info">Giao dịch đã kết thúc với trạng thái {session.status}.</Alert>
          ) : null}
        </div>
      </div>
    </div>
  );
}
