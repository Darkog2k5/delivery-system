import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Lock, Phone, UserPlus, LogIn, ShieldCheck, KeyRound, ArrowLeft } from 'lucide-react';
import { ApiError, saveAuthSession, fdeliApi, spxApi } from '../services/api';
import { ForgotPasswordResult } from '../types/api';

export function AuthPage() {
  const navigate = useNavigate();
  const [mode, setMode] = useState<'login' | 'register' | 'forgot'>('login');
  const [info, setInfo] = useState<string | null>(null);
  const [forgotId, setForgotId] = useState('');
  const [otpSent, setOtpSent] = useState<ForgotPasswordResult | null>(null);
  const [otp, setOtp] = useState('');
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
      if (!auth.accessToken) {
        // UC24: Shipper mới đăng ký phải chờ Admin duyệt hồ sơ
        setMode('login');
        setIdentifier(phone);
        setInfo(
          `Đã tạo hồ sơ tài xế ${auth.user.userCode}. Hồ sơ đang chờ Quản trị viên duyệt, bạn sẽ đăng nhập được sau khi được duyệt.`,
        );
        return;
      }
      saveAuthSession(auth);
      redirectByRole(auth.user.role);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Đăng ký thất bại');
    } finally {
      setLoading(false);
    }
  };

  // ---------------- UC03: Quên mật khẩu (2 bước: nhận OTP → đặt mật khẩu mới) ----------------
  const handleRequestOtp = async (e?: React.FormEvent) => {
    e?.preventDefault();
    setLoading(true);
    setError(null);
    setInfo(null);
    try {
      const res = await spxApi.forgotPassword(forgotId);
      setOtpSent(res);
      setOtp('');
      setInfo(
        `Mã OTP đã gửi tới ${res.maskedPhone}, có hiệu lực ${Math.round(res.expiresInSeconds / 60)} phút (tối đa ${res.maxAttempts} lần nhập).`,
      );
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Không gửi được mã OTP');
    } finally {
      setLoading(false);
    }
  };

  const handleResetPassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (newPassword !== confirmPassword) {
      setError('Mật khẩu nhập lại không khớp');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      await spxApi.resetPassword(forgotId, otp, newPassword);
      setMode('login');
      setIdentifier(forgotId);
      setPassword('');
      setOtpSent(null);
      setNewPassword('');
      setConfirmPassword('');
      setInfo('Đặt lại mật khẩu thành công. Vui lòng đăng nhập bằng mật khẩu mới.');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Đặt lại mật khẩu thất bại');
    } finally {
      setLoading(false);
    }
  };

  const openForgot = () => {
    setMode('forgot');
    setForgotId(identifier);
    setOtpSent(null);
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
              <KeyRound className="h-4 w-4 text-spx-orange" /> Khôi phục mật khẩu bằng OTP (UC03)
            </div>

            <form onSubmit={handleRequestOtp} className="space-y-3">
              <label className="block text-xs font-semibold text-slate-700">
                Số điện thoại hoặc Mã tài khoản
              </label>
              <div className="flex gap-2">
                <input
                  type="text"
                  required
                  value={forgotId}
                  disabled={!!otpSent}
                  onChange={(e) => setForgotId(e.target.value)}
                  placeholder="VD: 0988000001"
                  className="flex-1 rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none disabled:bg-slate-50"
                />
                <button
                  type="submit"
                  disabled={loading}
                  className="rounded-xl bg-spx-orange px-3 text-xs font-bold text-white hover:bg-spx-dark disabled:opacity-60"
                >
                  {otpSent ? 'Gửi lại mã' : 'Gửi mã OTP'}
                </button>
              </div>
            </form>

            {otpSent && (
              <form onSubmit={handleResetPassword} className="space-y-3 border-t border-slate-100 pt-4">
                {otpSent.demoOtp && (
                  <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-[11px] text-amber-800">
                    Môi trường demo chưa tích hợp nhà mạng SMS — mã OTP mô phỏng:{' '}
                    <span className="font-mono text-sm font-bold tracking-widest">{otpSent.demoOtp}</span>
                  </div>
                )}
                <div>
                  <label className="block text-xs font-semibold text-slate-700">Mã OTP (6 chữ số)</label>
                  <input
                    type="text"
                    required
                    inputMode="numeric"
                    pattern="\d{6}"
                    maxLength={6}
                    value={otp}
                    onChange={(e) => setOtp(e.target.value.replace(/\D/g, ''))}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-center font-mono text-lg tracking-[0.5em] focus:border-spx-orange focus:outline-none"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-slate-700">Mật khẩu mới (tối thiểu 6 ký tự)</label>
                  <input
                    type="password"
                    required
                    minLength={6}
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold text-slate-700">Nhập lại mật khẩu mới</label>
                  <input
                    type="password"
                    required
                    minLength={6}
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
              </form>
            )}
          </div>
        ) : mode === 'login' ? (
          <form onSubmit={handleLogin} className="mt-5 space-y-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Số điện thoại hoặc Mã tài khoản
              </label>
              <div className="relative mt-1">
                <Phone className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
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
              <label className="block text-xs font-semibold text-slate-700">
                Mật khẩu
              </label>
              <div className="relative mt-1">
                <Lock className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                <input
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
              <label className="block text-xs font-semibold text-slate-700">
                Họ và tên / Tên Shop
              </label>
              <input
                type="text"
                required
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
                placeholder="VD: Cửa Hàng Thời Trang ABC"
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Số điện thoại
              </label>
              <input
                type="text"
                required
                value={phone}
                onChange={(e) => setPhone(e.target.value)}
                placeholder="VD: 0901234567"
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Vai trò tài khoản
              </label>
              <select
                value={role}
                onChange={(e) => setRole(e.target.value as 'CUSTOMER' | 'SHIPPER')}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              >
                <option value="CUSTOMER">Shop / Người gửi hàng (ROLE_CUSTOMER)</option>
                <option value="SHIPPER">Tài xế giao nhận (ROLE_SHIPPER)</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Địa chỉ mặc định
              </label>
              <input
                type="text"
                value={defaultAddress}
                onChange={(e) => setDefaultAddress(e.target.value)}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700">
                Mật khẩu (tối thiểu 6 ký tự)
              </label>
              <input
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
    </div>
  );
}
