import { useEffect, useState } from 'react';
import { Navigate } from 'react-router-dom';
import { CheckCircle2, Lock, RefreshCw, Search, ShieldAlert, Unlock, UserCheck, Users, XCircle } from 'lucide-react';
import { ApiError, getStoredUser, spxApi } from '../services/api';
import { UserInfo } from '../types/api';
import { formatDateTime } from '../utils/status';
import { Pagination, usePaged } from '../components/ui';
import { Dialog } from '../components/Dialog';

const ROLE_LABEL: Record<string, string> = {
  ROLE_ADMIN: 'Quản trị viên',
  ROLE_CUSTOMER: 'Shop',
  ROLE_SHIPPER: 'Tài xế',
};

const HUBS = ['HUB-Q1', 'HUB-TD', 'HUB-BT', 'HUB-TB'];

type Action =
  | { kind: 'lock'; user: UserInfo }
  | { kind: 'review'; user: UserInfo; approved: boolean };

/** UC24: Quản trị người dùng — khóa/mở khóa tài khoản, duyệt hồ sơ tài xế. */
export function AdminUsersPage() {
  const me = getStoredUser();
  const [users, setUsers] = useState<UserInfo[]>([]);
  const [role, setRole] = useState('');
  const [status, setStatus] = useState('ALL');
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [action, setAction] = useState<Action | null>(null);
  const [reason, setReason] = useState('');
  const [hubCode, setHubCode] = useState('');
  const [pendingCount, setPendingCount] = useState(0);
  const paged = usePaged(users, 10, `${role}|${status}`);

  const load = async () => {
    setLoading(true);
    try {
      const [list, pending] = await Promise.all([
        spxApi.searchUsers({ role, status, keyword: keyword.trim() }),
        spxApi.searchUsers({ role: 'SHIPPER', status: 'PENDING' }),
      ]);
      setUsers(list);
      setPendingCount(pending.length);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Không tải được danh sách người dùng');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (me?.role === 'ROLE_ADMIN') load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [role, status]);

  if (!me) return <Navigate to="/login" replace />;
  if (me.role !== 'ROLE_ADMIN') return <Navigate to="/" replace />;

  const openAction = (a: Action) => {
    setAction(a);
    setReason('');
    setHubCode(a.user.hubCode || 'HUB-Q1');
    setError(null);
    setSuccess(null);
  };

  const submitAction = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!action) return;
    try {
      if (action.kind === 'lock') {
        const willLock = action.user.active !== false;
        await spxApi.updateUserStatus(action.user.userCode, !willLock, reason || undefined);
        setSuccess(`${willLock ? 'Đã khóa' : 'Đã mở khóa'} tài khoản ${action.user.userCode}`);
      } else {
        await spxApi.reviewShipper(action.user.userCode, action.approved, reason || undefined,
          action.approved ? hubCode : undefined);
        setSuccess(`${action.approved ? 'Đã duyệt' : 'Đã từ chối'} hồ sơ tài xế ${action.user.userCode}`);
      }
      setAction(null);
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Thao tác thất bại');
      setAction(null);
    }
  };

  const statusBadge = (u: UserInfo) => {
    if (u.active === false)
      return <span className="rounded-full bg-rose-100 px-2 py-0.5 text-[11px] font-bold text-rose-700">Đã khóa</span>;
    if (u.approvalStatus === 'PENDING')
      return <span className="rounded-full bg-amber-100 px-2 py-0.5 text-[11px] font-bold text-amber-700">Chờ duyệt</span>;
    if (u.approvalStatus === 'REJECTED')
      return <span className="rounded-full bg-slate-200 px-2 py-0.5 text-[11px] font-bold text-slate-600">Bị từ chối</span>;
    return <span className="rounded-full bg-emerald-100 px-2 py-0.5 text-[11px] font-bold text-emerald-700">Hoạt động</span>;
  };

  return (
    <div className="mx-auto max-w-7xl px-4 py-7 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="flex items-center gap-2 text-2xl font-bold text-slate-900">
            <Users className="h-6 w-6 text-spx-orange" /> Quản trị người dùng
          </h1>
          <p className="text-sm text-slate-500">Khóa / mở khóa tài khoản vi phạm · Duyệt hồ sơ tài xế mới đăng ký</p>
        </div>
        {pendingCount > 0 && (
          <button
            type="button"
            onClick={() => {
              setRole('SHIPPER');
              setStatus('PENDING');
            }}
            className="inline-flex items-center gap-2 rounded-xl border border-amber-300 bg-amber-50 px-4 py-2 text-sm font-bold text-amber-800"
          >
            <ShieldAlert className="h-4 w-4" /> {pendingCount} hồ sơ tài xế chờ duyệt
          </button>
        )}
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          load();
        }}
        className="mt-5 flex flex-wrap items-end gap-3 rounded-2xl border border-slate-200 bg-white p-4 shadow-sm"
      >
        <div>
          <label htmlFor="users-role" className="block text-[11px] font-semibold text-slate-500">Vai trò</label>
          <select id="users-role" value={role} onChange={(e) => setRole(e.target.value)} className="mt-1 rounded-xl border border-slate-200 px-3 py-2 text-xs">
            <option value="">Tất cả</option>
            <option value="CUSTOMER">Shop</option>
            <option value="SHIPPER">Tài xế</option>
            <option value="ADMIN">Quản trị viên</option>
          </select>
        </div>
        <div>
          <label htmlFor="users-status" className="block text-[11px] font-semibold text-slate-500">Trạng thái</label>
          <select id="users-status" value={status} onChange={(e) => setStatus(e.target.value)} className="mt-1 rounded-xl border border-slate-200 px-3 py-2 text-xs">
            <option value="ALL">Tất cả</option>
            <option value="ACTIVE">Hoạt động</option>
            <option value="LOCKED">Đã khóa</option>
            <option value="PENDING">Chờ duyệt</option>
            <option value="REJECTED">Bị từ chối</option>
          </select>
        </div>
        <div className="flex-1 min-w-[200px]">
          <label htmlFor="users-keyword" className="block text-[11px] font-semibold text-slate-500">Tìm theo mã, tên, SĐT</label>
          <div className="relative mt-1">
            <Search className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
            <input
              id="users-keyword"
              value={keyword}
              onChange={(e) => setKeyword(e.target.value)}
              placeholder="VD: SHOP_02 hoặc 0988..."
              className="w-full rounded-xl border border-slate-200 py-2 pl-9 pr-3 text-xs"
            />
          </div>
        </div>
        <button type="submit" className="inline-flex items-center gap-1.5 rounded-xl bg-spx-orange px-4 py-2 text-xs font-bold text-white hover:bg-spx-dark">
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} /> Lọc
        </button>
      </form>

      {error && (
        <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-semibold text-rose-700">{error}</div>
      )}
      {success && (
        <div className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-semibold text-emerald-700">{success}</div>
      )}

      <div className="mt-5 overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
        <table className="min-w-full text-xs">
          <thead className="bg-slate-50 text-left text-[11px] uppercase tracking-wider text-slate-500">
            <tr>
              <th className="px-4 py-3">Tài khoản</th>
              <th className="px-4 py-3">Vai trò</th>
              <th className="px-4 py-3">Liên hệ</th>
              <th className="px-4 py-3">Trạng thái</th>
              <th className="px-4 py-3">Ngày tạo</th>
              <th className="px-4 py-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {users.length === 0 && (
              <tr>
                <td colSpan={6} className="px-4 py-8 text-center text-slate-400">
                  {loading ? 'Đang tải...' : 'Không có người dùng phù hợp'}
                </td>
              </tr>
            )}
            {paged.pageItems.map((u) => {
              const isSelf = u.userCode === me.userCode;
              const isAdmin = u.role === 'ROLE_ADMIN';
              return (
                <tr key={u.userCode} className="hover:bg-slate-50/60">
                  <td className="px-4 py-3">
                    <div className="font-bold text-slate-900">{u.userCode}</div>
                    <div className="text-slate-500">{u.fullName}</div>
                  </td>
                  <td className="px-4 py-3">
                    {ROLE_LABEL[u.role] || u.role}
                    {u.hubCode && <div className="text-[11px] text-slate-400">{u.hubCode}</div>}
                  </td>
                  <td className="px-4 py-3">
                    <div>{u.phone}</div>
                    {u.email && <div className="text-slate-400">{u.email}</div>}
                  </td>
                  <td className="px-4 py-3">
                    {statusBadge(u)}
                    {u.active === false && u.lockReason && (
                      <div className="mt-1 max-w-[220px] text-[11px] text-rose-600">Lý do: {u.lockReason}</div>
                    )}
                    {u.approvalNote && u.approvalStatus !== 'PENDING' && u.role === 'ROLE_SHIPPER' && (
                      <div className="mt-1 max-w-[220px] text-[11px] text-slate-500">Ghi chú duyệt: {u.approvalNote}</div>
                    )}
                  </td>
                  <td className="px-4 py-3 text-slate-500">{u.createdAt ? formatDateTime(u.createdAt) : '—'}</td>
                  <td className="px-4 py-3">
                    <div className="flex justify-end gap-1.5">
                      {u.role === 'ROLE_SHIPPER' && u.approvalStatus !== 'APPROVED' && (
                        <button
                          type="button"
                          onClick={() => openAction({ kind: 'review', user: u, approved: true })}
                          className="inline-flex items-center gap-1 rounded-lg bg-emerald-600 px-2.5 py-1.5 font-bold text-white hover:bg-emerald-700"
                        >
                          <UserCheck className="h-3.5 w-3.5" /> Duyệt
                        </button>
                      )}
                      {u.role === 'ROLE_SHIPPER' && u.approvalStatus === 'PENDING' && (
                        <button
                          type="button"
                          onClick={() => openAction({ kind: 'review', user: u, approved: false })}
                          className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1.5 font-bold text-slate-600 hover:bg-slate-100"
                        >
                          <XCircle className="h-3.5 w-3.5" /> Từ chối
                        </button>
                      )}
                      {!isSelf && !isAdmin && (
                        <button
                          type="button"
                          onClick={() => openAction({ kind: 'lock', user: u })}
                          className={`inline-flex items-center gap-1 rounded-lg px-2.5 py-1.5 font-bold ${
                            u.active === false
                              ? 'border border-emerald-300 text-emerald-700 hover:bg-emerald-50'
                              : 'border border-rose-300 text-rose-700 hover:bg-rose-50'
                          }`}
                        >
                          {u.active === false ? <Unlock className="h-3.5 w-3.5" /> : <Lock className="h-3.5 w-3.5" />}
                          {u.active === false ? 'Mở khóa' : 'Khóa'}
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <Pagination {...paged} onChange={paged.setPage} />

      {action && (
        <Dialog
          label={`${action.kind === 'lock' ? (action.user.active === false ? 'Mở khóa' : 'Khóa') : action.approved ? 'Duyệt tài xế' : 'Từ chối tài xế'} ${action.user.userCode}`}
          onClose={() => setAction(null)}
          className="bg-slate-900/40"
        >
          <form onSubmit={submitAction} className="w-full max-w-md space-y-3 rounded-2xl bg-white p-6 shadow-xl">
            <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
              {action.kind === 'lock' ? (
                action.user.active === false ? (
                  <>
                    <Unlock className="h-5 w-5 text-emerald-600" /> Mở khóa {action.user.userCode}
                  </>
                ) : (
                  <>
                    <Lock className="h-5 w-5 text-rose-600" /> Khóa {action.user.userCode}
                  </>
                )
              ) : action.approved ? (
                <>
                  <CheckCircle2 className="h-5 w-5 text-emerald-600" /> Duyệt tài xế {action.user.userCode}
                </>
              ) : (
                <>
                  <XCircle className="h-5 w-5 text-rose-600" /> Từ chối tài xế {action.user.userCode}
                </>
              )}
            </h2>
            <p className="text-xs text-slate-500">
              {action.user.fullName} · {action.user.phone}
            </p>
            {action.kind === 'lock' && action.user.active !== false && (
              <p className="rounded-lg bg-rose-50 px-3 py-2 text-[11px] text-rose-700">
                Tài khoản bị khóa sẽ không đăng nhập được và mọi phiên đang mở bị chặn ngay tại API Gateway.
              </p>
            )}
            {action.kind === 'review' && action.approved && (
              <div>
                <label htmlFor="users-hub-code" className="block text-xs font-semibold text-slate-700">Phân bổ về Hub</label>
                <select id="users-hub-code" value={hubCode} onChange={(e) => setHubCode(e.target.value)} className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm">
                  {Array.from(new Set([hubCode, ...HUBS])).filter(Boolean).map((h) => (
                    <option key={h} value={h}>
                      {h}
                    </option>
                  ))}
                </select>
              </div>
            )}
            {!(action.kind === 'lock' && action.user.active === false) && (
              <div>
                <label htmlFor="users-reason" className="block text-xs font-semibold text-slate-700">
                  {action.kind === 'lock' ? 'Lý do khóa' : 'Ghi chú'}
                </label>
                <textarea
                  id="users-reason"
                  maxLength={255}
                  rows={3}
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                  placeholder={
                    action.kind === 'lock'
                      ? 'VD: Gửi hàng cấm, bom hàng nhiều lần...'
                      : action.approved
                        ? 'VD: Đã xác minh CCCD và GPLX'
                        : 'VD: Thiếu ảnh giấy phép lái xe'
                  }
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm"
                />
              </div>
            )}
            <div className="flex justify-end gap-2 pt-1">
              <button type="button" onClick={() => setAction(null)} className="rounded-xl border border-slate-200 px-4 py-2 text-xs font-bold text-slate-600">
                Hủy
              </button>
              <button type="submit" className="rounded-xl bg-spx-orange px-4 py-2 text-xs font-bold text-white hover:bg-spx-dark">
                Xác nhận
              </button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}
