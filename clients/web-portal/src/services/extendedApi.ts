import { request, requestForm, requestRaw } from './api';
import type { DispatchOrder, ShipperProfile } from '../types/api';
import type {
  AutoAssignResult,
  AutoAssignSettings,
  BulkResult,
  CodRemittance,
  CodSummary,
  Complaint,
  ComplaintType,
  CreatePaymentResult,
  EtaAccuracyReport,
  EtaDataSource,
  EtaRetrainStatus,
  FeeConfig,
  FeeConfigInput,
  HubInput,
  HubWithStats,
  NotificationItem,
  OptimizedRoute,
  OutboxMessage,
  OutboxResult,
  PackageTemplate,
  PackageTemplateInput,
  PaymentStatus,
  PublicShipperLocation,
  Reconciliation,
  ReportSummary,
  SandboxSession,
  SandboxSignedParams,
  Settlement,
  ShipperCodOverview,
  ShipperRatingSummary,
  ShipperStats,
} from '../types/extended';

const enc = encodeURIComponent;
const json = (method: string, body?: unknown): RequestInit => ({
  method,
  body: body === undefined ? undefined : JSON.stringify(body),
});
const qs = (params: Record<string, string | number | undefined | null>) => {
  const q = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') q.set(k, String(v));
  });
  const s = q.toString();
  return s ? `?${s}` : '';
};

export const extApi = {
  // Mô hình ETA – đối chiếu thực tế & học lại (Admin)
  etaAccuracy: (source: EtaDataSource) => request<EtaAccuracyReport>(`/api/orders/reports/eta-accuracy${qs({ source })}`),
  etaRetrain: (source: EtaDataSource) => request<EtaRetrainStatus>(`/api/orders/reports/eta-retrain${qs({ source })}`, json('POST')),
  etaModelReset: () => request<EtaRetrainStatus>('/api/orders/reports/eta-retrain/reset', json('POST')),
  etaRetrainStatus: () => request<EtaRetrainStatus>('/api/eta/retrain/status', {}, false),

  // UC15 – Thông báo
  myNotifications: () => request<NotificationItem[]>('/api/notifications/my'),
  unreadCount: () => request<{ unread: number }>('/api/notifications/my/unread-count'),
  markRead: (id: string) => request<NotificationItem>(`/api/notifications/${enc(id)}/read`, json('PATCH')),
  markAllRead: () => request<{ updated: number }>('/api/notifications/my/read-all', json('PATCH')),

  // UC32 – Outbox
  outbox: (p: { channel?: string; status?: string; trackingCode?: string } = {}) =>
    request<OutboxResult>(`/api/notifications/outbox${qs(p)}`),
  retryOutbox: (id: string) => request<OutboxMessage>(`/api/notifications/outbox/${enc(id)}/retry`, json('POST')),

  // UC25 – Hub & điều chuyển shipper
  hubs: () => request<HubWithStats[]>('/api/dispatch/hubs'),
  createHub: (body: HubInput) => request<HubWithStats>('/api/dispatch/hubs', json('POST', body)),
  updateHub: (code: string, body: HubInput) => request<HubWithStats>(`/api/dispatch/hubs/${enc(code)}`, json('PUT', body)),
  deleteHub: (code: string) => request<{ deleted: boolean }>(`/api/dispatch/hubs/${enc(code)}`, json('DELETE')),
  updateShipper: (code: string, body: { hubCode?: string; vehiclePlate?: string }) =>
    request<ShipperProfile>(`/api/dispatch/shippers/${enc(code)}`, json('PATCH', body)),

  // UC22 – COD shipper
  shipperCod: (shipperCode?: string) => request<ShipperCodOverview>(`/api/dispatch/shipper/cod${qs({ shipperCode })}`),
  remitCod: (note?: string) => request<CodRemittance>('/api/dispatch/shipper/cod/remit', json('POST', { note })),
  remittances: (status?: string) =>
    request<{ pendingAmount: number; remittances: CodRemittance[] }>(`/api/dispatch/cod/remittances${qs({ status })}`),
  confirmRemittance: (code: string, receivedAmount: number, note?: string) =>
    request<CodRemittance>(`/api/dispatch/cod/remittances/${enc(code)}/confirm`, json('PATCH', { receivedAmount, note })),
  rejectRemittance: (code: string, note: string) =>
    request<CodRemittance>(`/api/dispatch/cod/remittances/${enc(code)}/reject`, json('PATCH', { note })),

  // UC23 – Thống kê
  shipperStats: (days = 7, shipperCode?: string) => request<ShipperStats>(`/api/dispatch/shipper/stats${qs({ days, shipperCode })}`),

  // UC19/UC31 – Lộ trình, GPS
  shipperRoute: (type: 'delivery' | 'pickup', shipperCode?: string) =>
    request<OptimizedRoute>(`/api/dispatch/shipper/route${qs({ type, shipperCode })}`),
  sendLocation: (lat: number, lng: number, accuracy?: number) =>
    request<{ lat: number; lng: number; updatedAt: string }>('/api/dispatch/shipper/location', json('POST', { lat, lng, accuracy })),
  // UC26 (mở rộng) – Gợi ý / tự động gán đơn
  autoAssignSettings: () => request<AutoAssignSettings>('/api/dispatch/assign/auto/settings'),
  updateAutoAssignSettings: (body: { enabled?: boolean; maxActiveOrders?: number }) =>
    request<AutoAssignSettings>('/api/dispatch/assign/auto/settings', json('PATCH', body)),
  previewAutoAssign: (body: { hubCode?: string; trackingCodes?: string[] } = {}) =>
    request<AutoAssignResult>('/api/dispatch/assign/auto/preview', json('POST', body)),
  runAutoAssign: (body: { hubCode?: string; trackingCodes?: string[] } = {}) =>
    request<AutoAssignResult>('/api/dispatch/assign/auto', json('POST', body)),
  publicShipperLocation: (trackingCode: string) =>
    request<PublicShipperLocation>(`/api/dispatch/public/orders/${enc(trackingCode)}/shipper-location`, {}, false),

  // UC33 – Ảnh minh chứng
  uploadProof: (trackingCode: string, file: File) => {
    const form = new FormData();
    form.append('photo', file);
    return requestForm<{ trackingCode: string; proofImageUrl: string; sizeBytes: number }>(
      `/api/dispatch/orders/${enc(trackingCode)}/proof`,
      form,
    );
  },
  /** Ảnh minh chứng cần JWT → tải blob rồi tạo object URL để hiển thị. */
  proofObjectUrl: async (proofUrl: string) => {
    const res = await requestRaw(proofUrl);
    return URL.createObjectURL(await res.blob());
  },
  deliverWithProof: (trackingCode: string, payload: { proofImageUrl?: string; codCollected?: boolean; receiverSignature?: string }) =>
    request<DispatchOrder>(`/api/dispatch/orders/${enc(trackingCode)}/deliver`, json('POST', payload)),

  // UC14 – Đánh giá
  rateShipper: (trackingCode: string, stars: number, comment?: string) =>
    request<unknown>(`/api/orders/${enc(trackingCode)}/rating`, json('POST', { stars, comment })),
  shipperRatings: () => request<ShipperRatingSummary[]>('/api/orders/ratings/shippers'),
  shipperRatingDetail: (shipperCode: string) => request<ShipperRatingSummary>(`/api/orders/ratings/shippers/${enc(shipperCode)}`),
  myRatings: () => request<ShipperRatingSummary>('/api/orders/ratings/me'),

  // UC13/UC27 – Khiếu nại
  createComplaint: (body: { trackingCode: string; complaintType: ComplaintType; description: string; requestedAmount?: number }) =>
    request<Complaint>('/api/orders/complaints', json('POST', body)),
  myComplaints: () => request<Complaint[]>('/api/orders/complaints/my'),
  allComplaints: (status?: string) => request<Complaint[]>(`/api/orders/complaints${qs({ status })}`),
  reviewComplaint: (code: string) => request<Complaint>(`/api/orders/complaints/${enc(code)}/review`, json('PATCH')),
  resolveComplaint: (code: string, body: { approved: boolean; compensationAmount?: number; note?: string }) =>
    request<Complaint>(`/api/orders/complaints/${enc(code)}/resolve`, json('PATCH', body)),

  // UC12/UC29 – Dòng tiền & đối soát
  codSummary: () => request<CodSummary>('/api/orders/cod/summary'),
  mySettlements: () => request<Settlement[]>('/api/orders/settlements/my'),
  reconciliation: () => request<Reconciliation>('/api/orders/settlements/reconciliation'),
  runSettlement: (customerCode?: string) =>
    request<Settlement[]>(`/api/orders/settlements/run${qs({ customerCode })}`, json('POST')),

  // UC28 – Cấu hình phí & báo cáo
  feeConfig: () => request<FeeConfig>('/api/orders/fee-config'),
  feeHistory: () => request<FeeConfig[]>('/api/orders/fee-config/history'),
  updateFeeConfig: (body: FeeConfigInput) => request<FeeConfig>('/api/orders/fee-config', json('PUT', body)),
  report: (from?: string, to?: string) => request<ReportSummary>(`/api/orders/reports/summary${qs({ from, to })}`),

  // UC07 – Mẫu hàng & CSV
  templates: () => request<PackageTemplate[]>('/api/orders/templates'),
  createTemplate: (body: PackageTemplateInput) => request<PackageTemplate>('/api/orders/templates', json('POST', body)),
  updateTemplate: (id: number, body: PackageTemplateInput) =>
    request<PackageTemplate>(`/api/orders/templates/${id}`, json('PUT', body)),
  deleteTemplate: (id: number) => request<unknown>(`/api/orders/templates/${id}`, json('DELETE')),
  bulkSample: async () => (await requestRaw('/api/orders/bulk/sample')).text(),
  bulkImport: (body: {
    csvContent: string;
    senderAddress: string;
    senderDistrict: string;
    senderName?: string;
    senderPhone?: string;
    dryRun: boolean;
  }) => request<BulkResult>('/api/orders/bulk', json('POST', body)),

  // UC30 – Thanh toán Sandbox
  createPayment: (trackingCode: string) => request<CreatePaymentResult>(`/api/orders/${enc(trackingCode)}/payments`, json('POST')),
  paymentStatus: (txnRef: string) => request<PaymentStatus>(`/api/orders/payments/${enc(txnRef)}`),
  sandboxSession: (p: SandboxSignedParams) =>
    request<SandboxSession>('/api/orders/payments/sandbox/session', json('POST', p), false),
  sandboxPay: (p: SandboxSignedParams & { cardNumber: string; cardHolder: string; issueDate: string; otp: string }) =>
    request<PaymentStatus>('/api/orders/payments/sandbox/pay', json('POST', p), false),
  sandboxCancel: (p: SandboxSignedParams) =>
    request<PaymentStatus>('/api/orders/payments/sandbox/cancel', json('POST', p), false),
};

export const vnd = (n: number | null | undefined) => `${Number(n || 0).toLocaleString('vi-VN')}đ`;
export const fmtTime = (s?: string | null) => (s ? new Date(s).toLocaleString('vi-VN') : '—');
