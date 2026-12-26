import { useEffect, useState } from 'react';
import { RefreshCw, ShieldCheck } from 'lucide-react';
import { ApiError, spxApi } from '../services/api';
import { RecoveryCodesIssued, RecoveryCodesStatus } from '../types/api';
import { RecoveryCodesModal } from './RecoveryCodesModal';

const inputClass =
  'mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none';

/** Hồ sơ → Mật khẩu: xem số mã khôi phục còn lại và tạo bộ mã mới. */
export function RecoveryCodesSection({ userCode }: { userCode: string }) {
  const [status, setStatus] = useState<RecoveryCodesStatus | null>(null);
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [issued, setIssued] = useState<RecoveryCodesIssued | null>(null);

  const load = () =>
    spxApi
      .recoveryCodesStatus()
      .then(setStatus)
      .catch(() => setStatus(null));

  useEffect(() => {
    load();
  }, []);

  const regenerate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (status && status.remaining > 0 && !window.confirm('Tạo bộ mã mới sẽ hủy toàn bộ mã cũ. Tiếp tục?')) return;
    setBusy(true);
    setError(null);
    try {
      setIssued(await spxApi.regenerateRecoveryCodes(password));
      setPassword('');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Không tạo được bộ mã mới');
    } finally {
      setBusy(false);
    }
  };

  const remaining = status?.remaining ?? 0;
  const tone =
    !status || status.total === 0 || remaining === 0
      ? 'border-rose-200 bg-rose-50 text-rose-700'
      : remaining <= 2
        ? 'border-amber-200 bg-amber-50 text-amber-800'
        : 'border-emerald-200 bg-emerald-50 text-emerald-700';

  return (
    <div className="max-w-sm space-y-4">
      <div className="flex items-center gap-2 text-sm font-bold text-slate-900">
        <ShieldCheck className="h-4 w-4 text-spx-orange" /> Mã khôi phục mật khẩu
      </div>
      <p className="text-xs text-slate-500">
        Dùng khi quên mật khẩu (nút "Quên mật khẩu?" ở trang đăng nhập). Mỗi mã chỉ dùng được một lần.
      </p>

      <div className={`rounded-xl border px-3.5 py-2.5 text-xs font-semibold ${tone}`}>
        {!status || status.total === 0
          ? 'Tài khoản chưa có mã khôi phục. Hãy tạo bộ mã để có thể tự lấy lại mật khẩu.'
          : remaining === 0
            ? 'Bạn đã dùng hết mã khôi phục. Hãy tạo bộ mã mới.'
            : `Còn ${remaining}/${status.total} mã chưa dùng${
                status.generatedAt ? ` · tạo ngày ${new Date(status.generatedAt).toLocaleDateString('vi-VN')}` : ''
              }`}
      </div>

      {error && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-semibold text-rose-700">
          {error}
        </div>
      )}

      <form onSubmit={regenerate} className="space-y-3">
        <div>
          <label htmlFor="recovery-password" className="block text-xs font-semibold text-slate-700">Xác nhận mật khẩu hiện tại</label>
          <input
            id="recovery-password"
            type="password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            className={inputClass}
          />
        </div>
        <button
          type="submit"
          disabled={busy}
          className="inline-flex items-center gap-1.5 rounded-xl border border-spx-orange px-4 py-2 text-sm font-bold text-spx-orange hover:bg-orange-50 disabled:opacity-60"
        >
          <RefreshCw className="h-4 w-4" />
          {busy ? 'Đang tạo...' : status && status.total > 0 ? 'Tạo bộ mã mới' : 'Tạo mã khôi phục'}
        </button>
      </form>

      {issued && (
        <RecoveryCodesModal
          codes={issued.codes}
          userCode={userCode}
          subtitle="Bộ mã mới đã thay thế bộ cũ"
          onDone={() => {
            setIssued(null);
            load();
          }}
        />
      )}
    </div>
  );
}
