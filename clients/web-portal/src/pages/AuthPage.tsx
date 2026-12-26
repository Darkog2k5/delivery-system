import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Lock, Phone, UserPlus, LogIn, ShieldCheck, KeyRound, ArrowLeft } from 'lucide-react';
import { ApiError, saveAuthSession, fdeliApi, spxApi } from '../services/api';
import { AuthData } from '../types/api';
import { RecoveryCodesModal } from '../components/RecoveryCodesModal';

export function AuthPage() {
  const navigate = useNavigate();
  const [mode, setMode] = useState<'login' | 'register' | 'forgot'>('login');
  const [info, setInfo] = useState<string | null>(null);
  const [forgotId, setForgotId] = useState('');
  const [recoveryCode, setRecoveryCode] = useState('');
  /** Tài khoản vừa đăng ký, chờ người dùng xác nhận đã lưu mã khôi phục */
  const [pendingAuth, setPendingAuth] = useState<AuthData | null>(null);
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [identifier, setIdentifier] = useState('0988000001');
  const [password, setPassword] = useState('123456');
  const [fullName, setFullName] = useState('');
  const [phone, setPhone] = useState('');
  const [role, setRole] = useState<'CUSTOMER' | 'SHIPPER'>('CUSTOMER');
  const [defaultAddress, setDefaultAddress] = useState('Quận 1, TP. Hồ Chí Minh');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const redirectByRole = (userRole: string) => {
    if (userRole === 'ROLE_ADMIN') navigate('/admin');
    else if (userRole === 'ROLE_SHIPPER') navigate('/shipper');
    else navigate('/shop');
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const auth = await fdeliApi.login(identifier, password);
      saveAuthSession(auth);
      redirectByRole(auth.user.role);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Đăng nhập thất bại');
    } finally {
      setLoading(false);
    }
  };

  const handleRegister = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const auth = await fdeliApi.register({
        fullName,
        phone,
        password,
        role,
        defaultAddress,
      });
      if (auth.recoveryCodes?.length) {
        // Hiện bộ mã khôi phục một lần, người dùng xác nhận đã lưu rồi mới đi tiếp
        setPendingAuth(auth);
        return;
      }
      finishRegister(auth);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Đăng ký thất bại');
    } finally {
      setLoading(false);
    }
  };

  const finishRegister = (auth: AuthData) => {
    setPendingAuth(null);
    if (!auth.accessToken) {
      // Shipper mới đăng ký phải chờ Admin duyệt hồ sơ
      setMode('login');
      setIdentifier(phone);
      setInfo(
        `Đã tạo hồ sơ tài xế ${auth.user.userCode}. Hồ sơ đang chờ Quản trị viên duyệt, bạn sẽ đăng nhập được sau khi được duyệt.`,
      );
      return;
    }
    saveAuthSession(auth);
    redirectByRole(auth.user.role);
  };

  // ---------------- Quên mật khẩu: dùng 1 mã khôi phục để đặt mật khẩu mới ----------------
  const handleResetPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (newPassword !== confirmPassword) {
      setError('Mật khẩu nhập lại không khớp');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const res = await spxApi.recoverPassword(forgotId, recoveryCode, newPassword);
      setMode('login');
      setIdentifier(forgotId);
      setPassword('');
      setRecoveryCode('');
      setNewPassword('');
      setConfirmPassword('');
      setInfo(
        res.remainingCodes > 0
          ? `Đặt lại mật khẩu thành công. Bạn còn ${res.remainingCodes} mã khôi phục chưa dùng.`
          : 'Đặt lại mật khẩu thành công. Bạn đã dùng hết mã khôi phục — hãy vào Hồ sơ để tạo bộ mã mới.',
      );
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Đặt lại mật khẩu thất bại');
    } finally {
      setLoading(false);
    }
  };

  const openForgot = () => {
    setMode('forgot');
    setForgotId(identifier);
    setRecoveryCode('');
    setError(null);
    setInfo(null);
  };

  const fillDemo = (id: string) => {
    setMode('login');
    setIdentifier(id);
    setPassword('123456');
    setError(null);
  };

  return (
    <div className="mx-auto max-w-md px-4 py-12">
      <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-md">
        <div className="flex items-center gap-2.5 text-spx-orange">
          <ShieldCheck className="h-6 w-6" />
          <h1 className="text-xl font-bold text-slate-900">
            Đăng Nhập Hệ Thống FDeli (JWT RBAC)
          </h1>
        </div>
        <p className="mt-1 text-xs text-slate-500">
          Xác thực tập trung &amp; phân quyền tự động theo 3 vai trò qua API Gateway (:8080)
        </p>

        <div className="mt-5 grid grid-cols-2 rounded-xl bg-slate-100 p-1 text-xs font-bold">
          <button
            type="button"
            onClick={() => {
              setMode('login');
              setError(null);
              setInfo(null);
            }}
            className={`rounded-lg py-2 transition ${
              mode === 'login' ? 'bg-white text-spx-orange shadow-sm' : 'text-slate-600'
            }`}
          >
            Đăng nhập
          </button>
          <button
            type="button"
            onClick={() => {
              setMode('register');
              setError(null);
              setInfo(null);
            }}
            className={`rounded-lg py-2 transition ${
              mode === 'register' ? 'bg-white text-spx-orange shadow-sm' : 'text-slate-600'
            }`}
          >
            Đăng ký tài khoản
          </button>
        </div>

        {error && (
          <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-semibold text-rose-700">
            {error}
          </div>
        )}
        {info && (
          <div className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-3.5 py-2.5 text-xs font-semibold text-emerald-700">
            {info}
          </div>
        )}

        {mode === 'forgot' ? (
          <div className="mt-5 space-y-4">
            <button
              type="button"
              onClick={() => {
                setMode('login');
                setError(null);
                setInfo(null);
              }}
              className="inline-flex items-center gap-1 text-xs font-semibold text-slate-500 hover:text-spx-orange"
            >
              <ArrowLeft className="h-3.5 w-3.5" /> Quay lại đăng nhập
            </button>
            <div className="flex items-center gap-2 text-sm font-bold text-slate-900">
              <KeyRound className="h-4 w-4 text-spx-orange" /> Khôi phục mật khẩu bằng mã khôi phục
            </div>
            <p className="text-xs text-slate-500">
              Dùng một trong các mã khôi phục bạn nhận được khi đăng ký (hoặc khi tạo bộ mã mới trong Hồ sơ).
            </p>

            <form onSubmit={handleResetPassword} className="space-y-3">
              <div>
                <label htmlFor="auth-forgot-id" className="block text-xs font-semibold text-slate-700">Số điện thoại hoặc Mã tài khoản</label>
                <input
                  id="auth-forgot-id"
                  type="text"
                  required
                  name="username"
                  autoComplete="username"
                  value={forgotId}
                  onChange={(e) => setForgotId(e.target.value)}
                  placeholder="VD: 0988000001"
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
                />
              </div>
              <div>
                <label htmlFor="auth-recovery-code" className="block text-xs font-semibold text-slate-700">Mã khôi phục (8 chữ số)</label>
                <input
                  id="auth-recovery-code"
                  type="text"
                  required
                  inputMode="numeric"
                  name="recovery-code"
                  autoComplete="one-time-code"
                  pattern="\d{4}-\d{4}"
                  title="Mã gồm 8 chữ số, ví dụ 1234-5678"
                  maxLength={9}
                  value={recoveryCode}
                  onChange={(e) => {
                    const digits = e.target.value.replace(/\D/g, '').slice(0, 8);
                    setRecoveryCode(digits.length > 4 ? `${digits.slice(0, 4)}-${digits.slice(4)}` : digits);
                  }}
                  placeholder="1234-5678"
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-center font-mono text-lg tracking-[0.3em] focus:border-spx-orange focus:outline-none"
                />
              </div>
              <div>
                <label htmlFor="auth-new-password" className="block text-xs font-semibold text-slate-700">Mật khẩu mới (tối thiểu 6 ký tự)</label>
                <input
                  id="auth-new-password"
                  type="password"
                  required
                  minLength={6}
                  name="new-password"
                  autoComplete="new-password"
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
                />
              </div>
              <div>
                <label htmlFor="auth-confirm-password" className="block text-xs font-semibold text-slate-700">Nhập lại mật khẩu mới</label>
                <input
                  id="auth-confirm-password"
                  type="password"
                  required
                  minLength={6}
                  name="confirm-new-password"
                  autoComplete="new-password"
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
                />
              </div>
              <button
                type="submit"
                disabled={loading}
                className="flex w-full items-center justify-center gap-2 rounded-xl bg-spx-orange py-2.5 text-sm font-bold text-white hover:bg-spx-dark transition disabled:opacity-60"
              >
                <KeyRound className="h-4 w-4" />
                {loading ? 'Đang xử lý...' : 'Đặt lại mật khẩu'}
              </button>
              <p className="text-center text-[11px] text-slate-400">
                Mất cả mật khẩu lẫn mã khôi phục? Vui lòng liên hệ Quản trị viên để được cấp lại.
              </p>
            </form>
          </div>
        ) : mode === 'login' ? (
          <form onSubmit={handleLogin} className="mt-5 space-y-4">
            <div>
              <label htmlFor="auth-identifier" className="block text-xs font-semibold text-slate-700">
                Số điện thoại hoặc Mã tài khoản
              </label>
              <div className="relative mt-1">
                <Phone className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
                  id="auth-identifier"
                  type="text"
                  required
                  value={identifier}
                  onChange={(e) => setIdentifier(e.target.value)}
                  placeholder="VD: 0988000001 hoặc ADMIN_01"
                  className="w-full rounded-xl border border-slate-200 py-2 pl-9 pr-3 text-sm focus:border-spx-orange focus:outline-none"
                />
              </div>
            </div>

            <div>
              <label htmlFor="auth-password" className="block text-xs font-semibold text-slate-700">
                Mật khẩu
              </label>
              <div className="relative mt-1">
                <Lock className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
                  id="auth-password"
                  type="password"
                  required
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="w-full rounded-xl border border-slate-200 py-2 pl-9 pr-3 text-sm focus:border-spx-orange focus:outline-none"
                />
              </div>
            </div>

            <button
              type="submit"
              disabled={loading}
              className="flex w-full items-center justify-center gap-2 rounded-xl bg-spx-orange py-2.5 text-sm font-bold text-white hover:bg-spx-dark transition disabled:opacity-60"
            >
              <LogIn className="h-4 w-4" />
              {loading ? 'Đang xác thực...' : 'Đăng nhập'}
            </button>

            <div className="text-right">
              <button
                type="button"
                onClick={openForgot}
                className="text-xs font-semibold text-spx-orange hover:underline"
              >
                Quên mật khẩu?
              </button>
            </div>

            <div className="border-t border-slate-100 pt-4">
              <div className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">
                Điền nhanh tài khoản Demo (Pass: 123456)
              </div>
              <div className="mt-2 grid grid-cols-3 gap-2 text-xs">
                <button
                  type="button"
                  onClick={() => fillDemo('SHOP_01')}
                  className="rounded-lg border border-slate-200 py-1.5 font-semibold text-slate-700 hover:border-spx-orange hover:text-spx-orange"
                >
                  Shop 01
                </button>
                <button
                  type="button"
                  onClick={() => fillDemo('ADMIN_01')}
                  className="rounded-lg border border-slate-200 py-1.5 font-semibold text-slate-700 hover:border-spx-orange hover:text-spx-orange"
                >
                  Admin 01
                </button>
                <button
                  type="button"
                  onClick={() => fillDemo('SHIPPER_01')}
                  className="rounded-lg border border-slate-200 py-1.5 font-semibold text-slate-700 hover:border-spx-orange hover:text-spx-orange"
                >
                  Shipper 01
                </button>
              </div>
            </div>
          </form>
        ) : (
          <form onSubmit={handleRegister} className="mt-5 space-y-3.5">
            <div>
              <label htmlFor="auth-full-name" className="block text-xs font-semibold text-slate-700">
                Họ và tên / Tên Shop
              </label>
              <input
                id="auth-full-name"
                type="text"
                required
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
                placeholder="VD: Cửa Hàng Thời Trang ABC"
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label htmlFor="auth-phone" className="block text-xs font-semibold text-slate-700">
                Số điện thoại
              </label>
              <input
                id="auth-phone"
                type="text"
                required
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                placeholder="VD: 0901234567"
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label htmlFor="auth-role" className="block text-xs font-semibold text-slate-700">
                Vai trò tài khoản
              </label>
              <select
                id="auth-role"
                value={role}
                onChange={(e) => setRole(e.target.value as 'CUSTOMER' | 'SHIPPER')}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              >
                <option value="CUSTOMER">Shop / Người gửi hàng (ROLE_CUSTOMER)</option>
                <option value="SHIPPER">Tài xế giao nhận (ROLE_SHIPPER)</option>
              </select>
            </div>

            <div>
              <label htmlFor="auth-default-address" className="block text-xs font-semibold text-slate-700">
                Địa chỉ mặc định
              </label>
              <input
                id="auth-default-address"
                type="text"
                value={defaultAddress}
                onChange={(e) => setDefaultAddress(e.target.value)}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label htmlFor="auth-password-2" className="block text-xs font-semibold text-slate-700">
                Mật khẩu (tối thiểu 6 ký tự)
              </label>
              <input
                id="auth-password-2"
                type="password"
                required
                minLength={6}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <button
              type="submit"
              disabled={loading}
              className="flex w-full items-center justify-center gap-2 rounded-xl bg-spx-orange py-2.5 text-sm font-bold text-white hover:bg-spx-dark transition disabled:opacity-60"
            >
              <UserPlus className="h-4 w-4" />
              {loading ? 'Đang tạo tài khoản...' : 'Đăng ký ngay'}
            </button>
          </form>
        )}
      </div>

      {pendingAuth?.recoveryCodes && (
        <RecoveryCodesModal
          codes={pendingAuth.recoveryCodes}
          userCode={pendingAuth.user.userCode}
          subtitle={`Tài khoản ${pendingAuth.user.userCode} đã được tạo`}
          onDone={() => finishRegister(pendingAuth)}
        />
      )}
    </div>
  );
}
