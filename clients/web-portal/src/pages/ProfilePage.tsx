import { useEffect, useState } from 'react';
import { Navigate } from 'react-router-dom';
import {
  BookUser,
  KeyRound,
  MapPin,
  Pencil,
  Plus,
  Star,
  Trash2,
  UserCircle2,
  X,
} from 'lucide-react';
import { ApiError, getStoredUser, saveAuthSession, spxApi } from '../services/api';
import { RecoveryCodesSection } from '../components/RecoveryCodesSection';
import {
  AddressBookEntry,
  AddressInput,
  AddressType,
  DistrictLocation,
  UserInfo,
} from '../types/api';
import { Dialog } from '../components/Dialog';

type Tab = 'info' | 'password' | 'addresses';

const ADDRESS_TYPE_LABEL: Record<AddressType, string> = {
  PICKUP: 'Lấy hàng (người gửi)',
  DELIVERY: 'Giao hàng (người nhận)',
};

const EMPTY_ADDRESS: AddressInput = {
  addressType: 'DELIVERY',
  label: '',
  contactName: '',
  contactPhone: '',
  addressLine: '',
  district: 'Quận 1',
  isDefault: false,
};

const inputClass =
  'mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none';

/** UC04 (Quản lý hồ sơ cá nhân) + UC05 (Sổ địa chỉ). */
export function ProfilePage() {
  const stored = getStoredUser();
  const [tab, setTab] = useState<Tab>('info');
  const [me, setMe] = useState<UserInfo | null>(stored);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [profile, setProfile] = useState({
    fullName: stored?.fullName || '',
    email: stored?.email || '',
    defaultAddress: stored?.defaultAddress || '',
  });
  const [pw, setPw] = useState({ current: '', next: '', confirm: '' });

  const [addresses, setAddresses] = useState<AddressBookEntry[]>([]);
  const [locations, setLocations] = useState<DistrictLocation[]>([]);
  const [editing, setEditing] = useState<{ id: number | null; data: AddressInput } | null>(null);

  useEffect(() => {
    if (!stored) return;
    spxApi
      .getMe()
      .then((u) => {
        setMe(u);
        setProfile({ fullName: u.fullName, email: u.email || '', defaultAddress: u.defaultAddress || '' });
      })
      .catch(() => {});
    spxApi.getLocations().then(setLocations).catch(() => {});
    loadAddresses();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  if (!stored) return <Navigate to="/login" replace />;

  const flash = (msg: string) => {
    setSuccess(msg);
    setError(null);
  };
  const fail = (err: unknown, fallback: string) => {
    setError(err instanceof ApiError ? err.message : fallback);
    setSuccess(null);
  };

  async function loadAddresses() {
    try {
      setAddresses(await spxApi.listAddresses());
    } catch (err) {
      fail(err, 'Không tải được sổ địa chỉ');
    }
  }

  const saveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try {
      const auth = await spxApi.updateProfile({
        fullName: profile.fullName,
        email: profile.email || undefined,
        defaultAddress: profile.defaultAddress || undefined,
      });
      saveAuthSession(auth); // JWT mới chứa họ tên đã cập nhật
      setMe(auth.user);
      flash('Cập nhật hồ sơ thành công');
    } catch (err) {
      fail(err, 'Cập nhật hồ sơ thất bại');
    } finally {
      setBusy(false);
    }
  };

  const savePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (pw.next !== pw.confirm) {
      setError('Mật khẩu nhập lại không khớp');
      return;
    }
    setBusy(true);
    try {
      await spxApi.changePassword(pw.current, pw.next);
      setPw({ current: '', next: '', confirm: '' });
      flash('Đổi mật khẩu thành công');
    } catch (err) {
      fail(err, 'Đổi mật khẩu thất bại');
    } finally {
      setBusy(false);
    }
  };

  const saveAddress = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing) return;
    setBusy(true);
    try {
      if (editing.id == null) {
        await spxApi.createAddress(editing.data);
        flash('Đã thêm địa chỉ vào sổ');
      } else {
        await spxApi.updateAddress(editing.id, editing.data);
        flash('Đã cập nhật địa chỉ');
      }
      setEditing(null);
      await loadAddresses();
    } catch (err) {
      fail(err, 'Lưu địa chỉ thất bại');
    } finally {
      setBusy(false);
    }
  };

  const makeDefault = async (id: number) => {
    try {
      await spxApi.setDefaultAddress(id);
      flash('Đã đặt làm địa chỉ mặc định');
      await loadAddresses();
    } catch (err) {
      fail(err, 'Không đặt được mặc định');
    }
  };

  const removeAddress = async (a: AddressBookEntry) => {
    if (!window.confirm(`Xóa địa chỉ "${a.label}"?`)) return;
    try {
      await spxApi.deleteAddress(a.id);
      flash('Đã xóa địa chỉ');
      await loadAddresses();
    } catch (err) {
      fail(err, 'Xóa địa chỉ thất bại');
    }
  };

  const tabBtn = (t: Tab, label: string, Icon: typeof UserCircle2) => (
    <button
      type="button"
      onClick={() => {
        setTab(t);
        setError(null);
        setSuccess(null);
      }}
      className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-2 text-xs font-bold transition ${
        tab === t ? 'bg-white text-spx-orange shadow-sm' : 'text-slate-600 hover:text-slate-900'
      }`}
    >
      <Icon className="h-4 w-4" />
      {label}
    </button>
  );

  return (
    <div className="mx-auto max-w-4xl px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Tài khoản của tôi</h1>
          <p className="text-xs text-slate-500">
            {me?.userCode} · {me?.role.replace('ROLE_', '')} · {me?.phone}
            {me?.hubCode ? ` · ${me.hubCode}` : ''}
          </p>
        </div>
        <div className="flex rounded-xl bg-slate-100 p-1">
          {tabBtn('info', 'Hồ sơ', UserCircle2)}
          {tabBtn('password', 'Mật khẩu', KeyRound)}
          {tabBtn('addresses', 'Sổ địa chỉ', BookUser)}
        </div>
      </div>

      {error && (
        <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-semibold text-rose-700">
          {error}
        </div>
      )}
      {success && (
        <div className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-3.5 py-2.5 text-xs font-semibold text-emerald-700">
          {success}
        </div>
      )}

      <div className="mt-5 rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        {tab === 'info' && (
          <form onSubmit={saveProfile} className="grid gap-4 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <label htmlFor="profile-full-name" className="block text-xs font-semibold text-slate-700">Họ và tên / Tên Shop</label>
              <input
                id="profile-full-name"
                required
                minLength={2}
                maxLength={120}
                value={profile.fullName}
                onChange={(e) => setProfile({ ...profile, fullName: e.target.value })}
                className={inputClass}
              />
            </div>
            <div>
              <label htmlFor="profile-phone" className="block text-xs font-semibold text-slate-700">Số điện thoại (định danh, không đổi được)</label>
              <input id="profile-phone" value={me?.phone || ''} disabled className={`${inputClass} bg-slate-50 text-slate-500`} />
            </div>
            <div>
              <label htmlFor="profile-email" className="block text-xs font-semibold text-slate-700">Email</label>
              <input
                id="profile-email"
                type="email"
                value={profile.email}
                onChange={(e) => setProfile({ ...profile, email: e.target.value })}
                placeholder="shop@example.com"
                className={inputClass}
              />
            </div>
            <div className="sm:col-span-2">
              <label htmlFor="profile-default-address" className="block text-xs font-semibold text-slate-700">Địa chỉ mặc định</label>
              <input
                id="profile-default-address"
                maxLength={255}
                value={profile.defaultAddress}
                onChange={(e) => setProfile({ ...profile, defaultAddress: e.target.value })}
                className={inputClass}
              />
            </div>
            <div className="sm:col-span-2">
              <button
                type="submit"
                disabled={busy}
                className="rounded-xl bg-spx-orange px-5 py-2.5 text-sm font-bold text-white hover:bg-spx-dark disabled:opacity-60"
              >
                {busy ? 'Đang lưu...' : 'Lưu thay đổi'}
              </button>
            </div>
          </form>
        )}

        {tab === 'password' && (
          <div className="grid gap-8 md:grid-cols-2">
            <form onSubmit={savePassword} className="max-w-sm space-y-4">
              <div>
                <label htmlFor="profile-current" className="block text-xs font-semibold text-slate-700">Mật khẩu hiện tại</label>
                <input
                  id="profile-current"
                  type="password"
                  required
                  value={pw.current}
                  onChange={(e) => setPw({ ...pw, current: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-next" className="block text-xs font-semibold text-slate-700">Mật khẩu mới (6–64 ký tự)</label>
                <input
                  id="profile-next"
                  type="password"
                  required
                  minLength={6}
                  maxLength={64}
                  value={pw.next}
                  onChange={(e) => setPw({ ...pw, next: e.target.value })}
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-confirm" className="block text-xs font-semibold text-slate-700">Nhập lại mật khẩu mới</label>
                <input
                  id="profile-confirm"
                  type="password"
                  required
                  minLength={6}
                  value={pw.confirm}
                  onChange={(e) => setPw({ ...pw, confirm: e.target.value })}
                  className={inputClass}
                />
              </div>
              <button
                type="submit"
                disabled={busy}
                className="rounded-xl bg-spx-orange px-5 py-2.5 text-sm font-bold text-white hover:bg-spx-dark disabled:opacity-60"
              >
                {busy ? 'Đang xử lý...' : 'Đổi mật khẩu'}
              </button>
            </form>
            <div className="border-t border-slate-100 pt-6 md:border-l md:border-t-0 md:pl-8 md:pt-0">
              <RecoveryCodesSection userCode={me?.userCode || stored.userCode} />
            </div>
          </div>
        )}

        {tab === 'addresses' && (
          <div>
            <div className="flex items-center justify-between">
              <p className="text-xs text-slate-500">
                Lưu sẵn địa chỉ lấy hàng / người nhận quen để chọn nhanh khi tạo đơn. Mỗi loại có 1 địa chỉ mặc định.
              </p>
              <button
                type="button"
                onClick={() => setEditing({ id: null, data: { ...EMPTY_ADDRESS } })}
                className="inline-flex items-center gap-1.5 rounded-xl bg-spx-orange px-3 py-2 text-xs font-bold text-white hover:bg-spx-dark"
              >
                <Plus className="h-4 w-4" /> Thêm địa chỉ
              </button>
            </div>

            {(['PICKUP', 'DELIVERY'] as AddressType[]).map((type) => {
              const list = addresses.filter((a) => a.addressType === type);
              return (
                <div key={type} className="mt-5">
                  <div className="text-[11px] font-bold uppercase tracking-wider text-slate-400">
                    {ADDRESS_TYPE_LABEL[type]} · {list.length}
                  </div>
                  {list.length === 0 && (
                    <div className="mt-2 rounded-xl border border-dashed border-slate-200 px-4 py-3 text-xs text-slate-400">
                      Chưa có địa chỉ nào.
                    </div>
                  )}
                  <div className="mt-2 grid gap-3 sm:grid-cols-2">
                    {list.map((a) => (
                      <div
                        key={a.id}
                        className={`rounded-xl border p-3.5 text-xs ${
                          a.isDefault ? 'border-spx-orange bg-spx-light/40' : 'border-slate-200'
                        }`}
                      >
                        <div className="flex items-start justify-between gap-2">
                          <div className="font-bold text-slate-900">
                            {a.label}
                            {a.isDefault && (
                              <span className="ml-2 rounded-full bg-spx-orange px-2 py-0.5 text-[10px] text-white">
                                Mặc định
                              </span>
                            )}
                          </div>
                          <div className="flex gap-1">
                            {!a.isDefault && (
                              <button
                                type="button"
                                title="Đặt làm mặc định"
                      aria-label={`Đặt làm mặc định: ${a.label || a.addressLine}`}
                                onClick={() => makeDefault(a.id)}
                                className="rounded p-1 text-slate-400 hover:text-amber-500"
                              >
                                <Star className="h-4 w-4" />
                              </button>
                            )}
                            <button
                              type="button"
                              title="Sửa"
                    aria-label={`Sửa địa chỉ: ${a.label || a.addressLine}`}
                              onClick={() =>
                                setEditing({
                                  id: a.id,
                                  data: {
                                    addressType: a.addressType,
                                    label: a.label,
                                    contactName: a.contactName,
                                    contactPhone: a.contactPhone,
                                    addressLine: a.addressLine,
                                    district: a.district,
                                    isDefault: a.isDefault,
                                  },
                                })
                              }
                              className="rounded p-1 text-slate-400 hover:text-spx-orange"
                            >
                              <Pencil className="h-4 w-4" />
                            </button>
                            <button
                              type="button"
                              title="Xóa"
                    aria-label={`Xóa địa chỉ: ${a.label || a.addressLine}`}
                              onClick={() => removeAddress(a)}
                              className="rounded p-1 text-slate-400 hover:text-rose-600"
                            >
                              <Trash2 className="h-4 w-4" />
                            </button>
                          </div>
                        </div>
                        <div className="mt-1.5 text-slate-700">
                          {a.contactName} · {a.contactPhone}
                        </div>
                        <div className="mt-0.5 flex items-center gap-1 text-slate-500">
                          <MapPin className="h-3.5 w-3.5" /> {a.addressLine}, {a.district}
                        </div>
                      </div>
                    ))}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {editing && (
        <Dialog label={editing.id == null ? 'Thêm địa chỉ mới' : 'Sửa địa chỉ'} onClose={() => setEditing(null)} className="bg-slate-900/40">
          <form
            onSubmit={saveAddress}
            className="w-full max-w-lg space-y-3 rounded-2xl bg-white p-6 shadow-xl"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold text-slate-900">
                {editing.id == null ? 'Thêm địa chỉ mới' : 'Sửa địa chỉ'}
              </h2>
              <button type="button" onClick={() => setEditing(null)} aria-label="Đóng" className="text-slate-400 hover:text-slate-700">
                <X className="h-5 w-5" />
              </button>
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label htmlFor="profile-address-type" className="block text-xs font-semibold text-slate-700">Loại địa chỉ</label>
                <select
                  id="profile-address-type"
                  value={editing.data.addressType}
                  onChange={(e) =>
                    setEditing({ ...editing, data: { ...editing.data, addressType: e.target.value as AddressType } })
                  }
                  className={inputClass}
                >
                  <option value="PICKUP">{ADDRESS_TYPE_LABEL.PICKUP}</option>
                  <option value="DELIVERY">{ADDRESS_TYPE_LABEL.DELIVERY}</option>
                </select>
              </div>
              <div>
                <label htmlFor="profile-label" className="block text-xs font-semibold text-slate-700">Tên gợi nhớ</label>
                <input
                  id="profile-label"
                  required
                  maxLength={60}
                  value={editing.data.label}
                  onChange={(e) => setEditing({ ...editing, data: { ...editing.data, label: e.target.value } })}
                  placeholder="VD: Kho Quận 1, Chị Lan"
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-contact-name" className="block text-xs font-semibold text-slate-700">Tên liên hệ</label>
                <input
                  id="profile-contact-name"
                  required
                  maxLength={120}
                  value={editing.data.contactName}
                  onChange={(e) => setEditing({ ...editing, data: { ...editing.data, contactName: e.target.value } })}
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-contact-phone" className="block text-xs font-semibold text-slate-700">Số điện thoại</label>
                <input
                  id="profile-contact-phone"
                  required
                  pattern="0\d{9,10}"
                  title="Bắt đầu bằng 0, gồm 10–11 chữ số"
                  value={editing.data.contactPhone}
                  onChange={(e) => setEditing({ ...editing, data: { ...editing.data, contactPhone: e.target.value } })}
                  className={inputClass}
                />
              </div>
              <div>
                <label htmlFor="profile-district" className="block text-xs font-semibold text-slate-700">Quận / Huyện</label>
                <select
                  id="profile-district"
                  value={editing.data.district}
                  onChange={(e) => setEditing({ ...editing, data: { ...editing.data, district: e.target.value } })}
                  className={inputClass}
                >
                  {(locations.length ? locations.map((l) => l.district) : [editing.data.district]).map((d) => (
                    <option key={d} value={d}>
                      {d}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="profile-address-line" className="block text-xs font-semibold text-slate-700">Địa chỉ chi tiết</label>
                <input
                  id="profile-address-line"
                  required
                  maxLength={255}
                  value={editing.data.addressLine}
                  onChange={(e) => setEditing({ ...editing, data: { ...editing.data, addressLine: e.target.value } })}
                  placeholder="Số nhà, tên đường"
                  className={inputClass}
                />
              </div>
            </div>
            <label className="flex items-center gap-2 text-xs font-semibold text-slate-700">
              <input
                type="checkbox"
                checked={!!editing.data.isDefault}
                onChange={(e) => setEditing({ ...editing, data: { ...editing.data, isDefault: e.target.checked } })}
              />
              Đặt làm địa chỉ mặc định cho loại này
            </label>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setEditing(null)}
                className="rounded-xl border border-slate-200 px-4 py-2 text-xs font-bold text-slate-600 hover:bg-slate-50"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={busy}
                className="rounded-xl bg-spx-orange px-4 py-2 text-xs font-bold text-white hover:bg-spx-dark disabled:opacity-60"
              >
                {busy ? 'Đang lưu...' : 'Lưu địa chỉ'}
              </button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}
