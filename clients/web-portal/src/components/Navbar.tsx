import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import {
  UserCircle2,
  Users,
  Package,
  Search,
  Store,
  LayoutDashboard,
  Truck,
  LogOut,
  LogIn,
  Settings2,
  Wallet,
} from 'lucide-react';
import { clearAuthSession, getStoredUser } from '../services/api';
import { NotificationBell } from './NotificationBell';

export function Navbar() {
  const location = useLocation();
  const navigate = useNavigate();
  const [, forceRender] = useState(0);
  const user = getStoredUser();

  // Cập nhật tên hiển thị khi đăng nhập / đổi hồ sơ / bị khóa tài khoản
  useEffect(() => {
    const onChange = () => forceRender((n) => n + 1);
    window.addEventListener('spx-auth-changed', onChange);
    return () => window.removeEventListener('spx-auth-changed', onChange);
  }, []);

  const handleLogout = () => {
    clearAuthSession();
    navigate('/login');
  };

  const navLinkClass = (path: string) => {
    const active = location.pathname === path || (path === '/' && location.pathname === '/track');
    return `inline-flex items-center gap-1.5 whitespace-nowrap px-2.5 py-1.5 rounded-lg text-[13px] font-medium transition ${
      active
        ? 'bg-spx-light text-spx-deep'
        : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
    }`;
  };

  return (
    <header className="sticky top-0 z-40 border-b border-slate-200 bg-white/95 backdrop-blur no-print">
      <div className="mx-auto flex max-w-7xl items-center justify-between gap-3 px-4 py-3 sm:px-6">
        <div className="flex items-center gap-3 min-w-0">
          <Link to="/" className="flex items-center gap-2.5 shrink-0">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-spx-dark text-white shadow-sm">
              <Package className="h-5 w-5" />
            </div>
            <div>
              <div className="text-base font-black tracking-tight text-slate-900">
                F<span className="text-spx-dark">Deli</span>
              </div>
              <div className="text-[11px] font-medium text-slate-500">
                Smart Nationwide Logistics
              </div>
            </div>
          </Link>

          <nav className="hidden lg:flex min-w-0 items-center gap-1 overflow-x-auto">
            <Link to="/" className={navLinkClass('/')}>
              <Search className="h-4 w-4" />
              Tra cứu vận đơn
            </Link>

            {(!user || user.role === 'ROLE_CUSTOMER' || user.role === 'ROLE_ADMIN') && (
              <Link to="/shop" className={navLinkClass('/shop')}>
                <Store className="h-4 w-4" />
                Gửi hàng / Shop
              </Link>
            )}

            {user?.role === 'ROLE_CUSTOMER' && (
              <Link to="/shop/finance" className={navLinkClass('/shop/finance')}>
                <Wallet className="h-4 w-4" />
                Tiền &amp; Tiện ích
              </Link>
            )}

            {(!user || user.role === 'ROLE_ADMIN') && (
              <Link to="/admin" className={navLinkClass('/admin')}>
                <LayoutDashboard className="h-4 w-4" />
                Điều phối Admin
              </Link>
            )}

            {user?.role === 'ROLE_ADMIN' && (
              <Link to="/admin/users" className={navLinkClass('/admin/users')}>
                <Users className="h-4 w-4" />
                Người dùng
              </Link>
            )}

            {user?.role === 'ROLE_ADMIN' && (
              <Link to="/admin/ops" className={navLinkClass('/admin/ops')}>
                <Settings2 className="h-4 w-4" />
                Vận hành
              </Link>
            )}

            {user?.role === 'ROLE_SHIPPER' && (<Link to="/shipper" className={navLinkClass('/shipper')}>
              <Truck className="h-4 w-4" />
              Tài xế Shipper
            </Link>)}
          </nav>
        </div>

        <div className="flex items-center gap-3 shrink-0">
          {user ? (
            <div className="flex items-center gap-2.5">
              <NotificationBell userCode={user.userCode} role={user.role} />
              <Link
                to="/profile"
                title="Tài khoản của tôi"
                className="flex items-center gap-2 rounded-lg px-2 py-1 hover:bg-slate-100"
              >
                <UserCircle2 className="h-5 w-5 text-slate-500" />
                <div className="hidden xl:block text-right whitespace-nowrap">
                  <div className="text-xs font-semibold text-slate-900">
                    {user.fullName}
                  </div>
                  <div className="text-[11px] text-slate-500">
                    {user.userCode} · {user.role.replace('ROLE_', '')}
                  </div>
                </div>
              </Link>
              <button
                onClick={handleLogout}
                className="inline-flex items-center gap-1.5 whitespace-nowrap rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100"
              >
                <LogOut className="h-3.5 w-3.5" />
                Đăng xuất
              </button>
            </div>
          ) : (
            <Link
              to="/login"
              className="inline-flex items-center gap-1.5 rounded-lg bg-spx-dark px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-spx-deep transition"
            >
              <LogIn className="h-4 w-4" />
              Đăng nhập
            </Link>
          )}
        </div>
      </div>

      {/* Mobile & tablet navigation strip (< 1024px) */}
      <div className="flex lg:hidden items-center gap-1 overflow-x-auto border-t border-slate-100 px-4 py-2">
        <Link to="/" className={navLinkClass('/')}>
          <Search className="h-3.5 w-3.5" />
          Tra cứu
        </Link>
        {(!user || user.role === 'ROLE_CUSTOMER' || user.role === 'ROLE_ADMIN') && (
          <Link to="/shop" className={navLinkClass('/shop')}>
            <Store className="h-3.5 w-3.5" />
            Gửi hàng
          </Link>
        )}
        {user?.role === 'ROLE_CUSTOMER' && (
          <Link to="/shop/finance" className={navLinkClass('/shop/finance')}>
            <Wallet className="h-3.5 w-3.5" />
            Tiền &amp; Tiện ích
          </Link>
        )}
        {(!user || user.role === 'ROLE_ADMIN') && (
          <Link to="/admin" className={navLinkClass('/admin')}>
            <LayoutDashboard className="h-3.5 w-3.5" />
            Điều phối
          </Link>
        )}
        {user?.role === 'ROLE_ADMIN' && (
          <Link to="/admin/users" className={navLinkClass('/admin/users')}>
            <Users className="h-3.5 w-3.5" />
            Người dùng
          </Link>
        )}
        {user?.role === 'ROLE_ADMIN' && (
          <Link to="/admin/ops" className={navLinkClass('/admin/ops')}>
            <Settings2 className="h-3.5 w-3.5" />
            Vận hành
          </Link>
        )}
        {user?.role === 'ROLE_SHIPPER' && (
          <Link to="/shipper" className={navLinkClass('/shipper')}>
            <Truck className="h-3.5 w-3.5" />
            Tài xế
          </Link>
        )}
      </div>
    </header>
  );
}
