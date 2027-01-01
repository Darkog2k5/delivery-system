import {
  AddressBookEntry,
  AddressInput,
  AuthData,
  ForgotPasswordResult,
  RecoverPasswordResult,
  RecoveryCodesIssued,
  RecoveryCodesStatus,
  DispatchDashboardData,
  DispatchOrder,
  DistrictLocation,
  EtaMetricsData,
  EtaPredictionResult,
  FeeCalculationResult,
  OrderItem,
  OrderLabel,
  PublicTrackingSummary,
  ShipperProfile,
  StandardResponse,
  TrackingReadModel,
  UserInfo,
} from '../types/api';

const GATEWAY_URL = (
  import.meta.env.VITE_API_GATEWAY_URL || 'http://localhost:8080'
).replace(/\/$/, '');

const TOKEN_KEY = 'fdeli_jwt_token';
const USER_KEY = 'fdeli_current_user';

export class ApiError extends Error {
  status: number;
  errorCode?: string;
  constructor(status: number, message: string, errorCode?: string) {
    super(message);
    this.status = status;
    this.errorCode = errorCode;
  }
}

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_KEY);
}

export function getStoredUser(): UserInfo | null {
  const raw = localStorage.getItem(USER_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as UserInfo;
  } catch {
    return null;
  }
}

export function saveAuthSession(auth: AuthData) {
  if (!auth.accessToken) return;
  localStorage.setItem(TOKEN_KEY, auth.accessToken);
  localStorage.setItem(USER_KEY, JSON.stringify(auth.user));
  window.dispatchEvent(new Event('spx-auth-changed'));
}

export function clearAuthSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
  window.dispatchEvent(new Event('spx-auth-changed'));
}

export async function request<T>(
  path: string,
  options: RequestInit = {},
  withAuth = true,
): Promise<T> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...((options.headers as Record<string, string>) || {}),
  };

  if (withAuth) {
    const token = getStoredToken();
    if (token) {
      headers['Authorization'] = `Bearer ${token}`;
    }
  }

  const res = await fetch(`${GATEWAY_URL}${path}`, {
    ...options,
    headers,
  });

  const payload = (await res.json()) as StandardResponse<T>;
  if (!res.ok) {
    const errData = (payload?.data || {}) as Record<string, any>;
    // UC24: tài khoản bị Admin khóa trong lúc đang đăng nhập → đăng xuất ngay
    if (withAuth && errData.errorCode === 'ERR_ACCOUNT_LOCKED') {
      clearAuthSession();
    }
    throw new ApiError(
      payload?.status || res.status,
      payload?.message || 'Yêu cầu thất bại',
      errData.errorCode,
    );
  }
  return payload.data;
}

/** Gọi API trả về dữ liệu nhị phân/văn bản (ảnh minh chứng, file CSV mẫu) kèm JWT. */
export async function requestRaw(path: string, options: RequestInit = {}): Promise<Response> {
  const headers: Record<string, string> = { ...((options.headers as Record<string, string>) || {}) };
  const token = getStoredToken();
  if (token) headers['Authorization'] = `Bearer ${token}`;
  const res = await fetch(`${GATEWAY_URL}${path}`, { ...options, headers });
  if (!res.ok) {
    let message = 'Yêu cầu thất bại';
    let errorCode: string | undefined;
    try {
      const payload = (await res.json()) as StandardResponse<Record<string, any>>;
      message = payload?.message || message;
      errorCode = payload?.data?.errorCode;
    } catch {
      /* không phải JSON */
    }
    throw new ApiError(res.status, message, errorCode);
  }
  return res;
}

/** Upload multipart (không đặt Content-Type để trình duyệt tự gắn boundary). */
export async function requestForm<T>(path: string, form: FormData): Promise<T> {
  const res = await requestRaw(path, { method: 'POST', body: form });
  const payload = (await res.json()) as StandardResponse<T>;
  return payload.data;
}

export const fdeliApi = {
  gatewayUrl: GATEWAY_URL,

  login: (identifier: string, password: string) =>
    request<AuthData>(
      '/api/auth/login',
      {
        method: 'POST',
        body: JSON.stringify({ identifier, password }),
      },
      false,
    ),

  register: (body: {
    fullName: string;
    phone: string;
    password: string;
    role: string;
    defaultAddress?: string;
  }) =>
    request<AuthData>(
      '/api/auth/register',
      {
        method: 'POST',
        body: JSON.stringify(body),
      },
      false,
    ),

  // ---------------- UC03: Quên mật khẩu ----------------
  forgotPassword: (identifier: string) =>
    request<ForgotPasswordResult>(
      '/api/auth/forgot-password',
      { method: 'POST', body: JSON.stringify({ identifier }) },
      false,
    ),

  resetPassword: (identifier: string, otp: string, newPassword: string) =>
    request<{ reset: boolean }>(
      '/api/auth/reset-password',
      { method: 'POST', body: JSON.stringify({ identifier, otp, newPassword }) },
      false,
    ),

  // ---------------- Quên mật khẩu bằng mã khôi phục (OTP ở trên giữ lại làm dự phòng) ----------------
  recoverPassword: (identifier: string, recoveryCode: string, newPassword: string) =>
    request<RecoverPasswordResult>(
      '/api/auth/recover',
      { method: 'POST', body: JSON.stringify({ identifier, recoveryCode, newPassword }) },
      false,
    ),

  recoveryCodesStatus: () => request<RecoveryCodesStatus>('/api/users/me/recovery-codes'),

  regenerateRecoveryCodes: (currentPassword: string) =>
    request<RecoveryCodesIssued>('/api/users/me/recovery-codes', {
      method: 'POST',
      body: JSON.stringify({ currentPassword }),
    }),

  // ---------------- UC04: Hồ sơ cá nhân ----------------
  getMe: () => request<UserInfo>('/api/auth/me'),

  updateProfile: (body: { fullName: string; email?: string; defaultAddress?: string }) =>
    request<AuthData>('/api/users/me', { method: 'PUT', body: JSON.stringify(body) }),

  changePassword: (currentPassword: string, newPassword: string) =>
    request<{ changed: boolean }>('/api/users/me/password', {
      method: 'PUT',
      body: JSON.stringify({ currentPassword, newPassword }),
    }),

  // ---------------- UC05: Sổ địa chỉ ----------------
  listAddresses: () => request<AddressBookEntry[]>('/api/users/me/addresses'),

  createAddress: (body: AddressInput) =>
    request<AddressBookEntry>('/api/users/me/addresses', { method: 'POST', body: JSON.stringify(body) }),

  updateAddress: (id: number, body: AddressInput) =>
    request<AddressBookEntry>(`/api/users/me/addresses/${id}`, { method: 'PUT', body: JSON.stringify(body) }),

  setDefaultAddress: (id: number) =>
    request<AddressBookEntry>(`/api/users/me/addresses/${id}/default`, { method: 'PATCH' }),

  deleteAddress: (id: number) =>
    request<{ deleted: boolean }>(`/api/users/me/addresses/${id}`, { method: 'DELETE' }),

  // ---------------- UC24: Quản trị người dùng ----------------
  searchUsers: (params: { role?: string; status?: string; keyword?: string }) => {
    const q = new URLSearchParams();
    if (params.role) q.set('role', params.role);
    if (params.status) q.set('status', params.status);
    if (params.keyword) q.set('keyword', params.keyword);
    const qs = q.toString();
    return request<UserInfo[]>(`/api/users${qs ? `?${qs}` : ''}`);
  },

  updateUserStatus: (userCode: string, active: boolean, reason?: string) =>
    request<UserInfo>(`/api/users/${encodeURIComponent(userCode)}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ active, reason }),
    }),

  reviewShipper: (userCode: string, approved: boolean, note?: string, hubCode?: string) =>
    request<UserInfo>(`/api/users/${encodeURIComponent(userCode)}/approval`, {
      method: 'PATCH',
      body: JSON.stringify({ approved, note, hubCode }),
    }),

  getLocations: () =>
    request<DistrictLocation[]>('/api/orders/locations', {}, false),

  calculateFee: (body: {
    senderAddress?: string;
    senderDistrict: string;
    receiverAddress?: string;
    receiverDistrict: string;
    actualWeightGram: number;
    lengthCm: number;
    widthCm: number;
    heightCm: number;
  }) =>
    request<FeeCalculationResult>(
      '/api/orders/calculate-fee',
      {
        method: 'POST',
        body: JSON.stringify(body),
      },
      false,
    ),

  predictEta: (body: {
    senderDistrict: string;
    receiverDistrict: string;
    actualWeightGram: number;
    lengthCm: number;
    widthCm: number;
    heightCm: number;
    distanceKm?: number;
  }) =>
    request<EtaPredictionResult>(
      '/api/eta/predict',
      {
        method: 'POST',
        body: JSON.stringify(body),
      },
      false,
    ),

  getEtaMetrics: () =>
    request<EtaMetricsData>('/api/eta/metrics', {}, false),

  createOrder: (body: {
    senderName?: string;
    senderPhone?: string;
    senderAddress: string;
    senderDistrict: string;
    receiverName: string;
    receiverPhone: string;
    receiverAddress: string;
    receiverDistrict: string;
    itemName: string;
    actualWeightGram: number;
    lengthCm: number;
    widthCm: number;
    heightCm: number;
    codAmount: number;
    note?: string;
  }) =>
    request<OrderItem>('/api/orders', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  getMyOrders: () => request<OrderItem[]>('/api/orders/my'),

  cancelOrder: (trackingCode: string, reason: string) =>
    request<OrderItem>(`/api/orders/${encodeURIComponent(trackingCode)}/cancel`, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),

  getOrderLabel: (trackingCode: string) =>
    request<OrderLabel>(`/api/orders/${encodeURIComponent(trackingCode)}/label`),

  trackOrderPublic: (trackingCode: string, receiverPhoneLast4?: string) =>
    request<TrackingReadModel>(
      `/api/tracking/${encodeURIComponent(trackingCode)}`,
      // 4 số cuối SĐT đi qua header (không qua URL) để không nằm trong log / lịch sử trình duyệt
      receiverPhoneLast4 ? { headers: { 'X-Receiver-Phone-Last4': receiverPhoneLast4 } } : {},
      true, // có token: chủ đơn / tài xế được gán / Admin nhận bản đầy đủ; không có: bản rút gọn
    ),

  getRecentPublicTracking: () =>
    request<PublicTrackingSummary[]>('/api/tracking/recent/public', {}, false),

  getDispatchDashboard: (params?: {
    status?: string;
    hubCode?: string;
    search?: string;
  }) => {
    const query = new URLSearchParams();
    if (params?.status) query.set('status', params.status);
    if (params?.hubCode) query.set('hubCode', params.hubCode);
    if (params?.search) query.set('search', params.search);
    const qs = query.toString();
    return request<DispatchDashboardData>(
      `/api/dispatch/dashboard${qs ? `?${qs}` : ''}`,
    );
  },

  assignShipper: (trackingCode: string, shipperCode: string, hubCode?: string) =>
    request<DispatchOrder>('/api/dispatch/assign', {
      method: 'POST',
      body: JSON.stringify({ trackingCode, shipperCode, hubCode }),
    }),

  getShipperProfile: (shipperCode?: string) =>
    request<ShipperProfile>(
      `/api/dispatch/shipper/profile${shipperCode ? `?shipperCode=${encodeURIComponent(shipperCode)}` : ''}`,
    ),

  setShipperOnline: (isOnline: boolean) =>
    request<ShipperProfile>('/api/dispatch/shipper/status', {
      method: 'PATCH',
      body: JSON.stringify({ isOnline }),
    }),

  getShipperOrders: (tab?: string, shipperCode?: string) => {
    const q = new URLSearchParams();
    if (tab) q.set('tab', tab);
    if (shipperCode) q.set('shipperCode', shipperCode);
    return request<DispatchOrder[]>(
      `/api/dispatch/shipper/orders${q.toString() ? `?${q.toString()}` : ''}`,
    );
  },

  confirmPickup: (trackingCode: string, scannedBarcode?: string) =>
    request<DispatchOrder>(
      `/api/dispatch/orders/${encodeURIComponent(trackingCode)}/pickup`,
      {
        method: 'POST',
        body: JSON.stringify({ scannedBarcode }),
      },
    ),

  advanceTransit: (trackingCode: string, targetStatus?: string) =>
    request<DispatchOrder>(
      `/api/dispatch/orders/${encodeURIComponent(trackingCode)}/transit`,
      {
        method: 'POST',
        body: JSON.stringify({ targetStatus }),
      },
    ),

  confirmDeliver: (
    trackingCode: string,
    payload: { receiverSignature?: string; codCollected?: boolean; note?: string; proofImageUrl?: string },
  ) =>
    request<DispatchOrder>(
      `/api/dispatch/orders/${encodeURIComponent(trackingCode)}/deliver`,
      {
        method: 'POST',
        body: JSON.stringify(payload),
      },
    ),

  reportFailure: (trackingCode: string, reason: string) =>
    request<DispatchOrder>(
      `/api/dispatch/orders/${encodeURIComponent(trackingCode)}/fail`,
      {
        method: 'POST',
        body: JSON.stringify({ reason }),
      },
    ),
};

export const spxApi = fdeliApi;
