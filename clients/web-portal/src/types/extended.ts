import type { HubInfo, OrderItem } from './api';

// ---------------- UC15: Thông báo ----------------
export interface NotificationItem {
  notificationId: string;
  targetUserCode: string;
  trackingCode: string;
  title: string;
  message: string;
  category: string;
  isRead: boolean;
  readAt?: string | null;
  createdAt: string;
}

// ---------------- UC32: Outbox SMS/Email ----------------
export interface OutboxAttemptLog {
  attempt: number;
  success: boolean;
  provider: string;
  errorCode?: string | null;
  detail: string;
  at: string;
}

export interface OutboxMessage {
  messageId: string;
  channel: 'SMS' | 'EMAIL';
  targetUserCode?: string | null;
  recipient: string;
  subject?: string | null;
  body: string;
  trackingCode?: string | null;
  category: string;
  status: 'PENDING' | 'SENT' | 'FAILED';
  attempts: number;
  maxAttempts: number;
  lastError?: string | null;
  providerMessageId?: string | null;
  logs: OutboxAttemptLog[];
  nextAttemptAt: string;
  createdAt: string;
  sentAt?: string | null;
}

export interface OutboxResult {
  summary: { total: number; sent: number; pending: number; failed: number };
  items: OutboxMessage[];
}

// ---------------- UC25: Hub ----------------
export interface HubInput {
  hubCode?: string;
  hubName: string;
  district: string;
  address: string;
  lat: number;
  lng: number;
}
export type HubWithStats = HubInfo & { lat: number; lng: number; shipperCount: number; onlineShippers: number; activeOrders: number };

// ---------------- UC22: COD shipper ----------------
export interface CodRemittance {
  remittanceCode: string;
  shipperCode: string;
  shipperName: string;
  hubCode: string;
  amount: number;
  orderCount: number;
  trackingCodes: string[];
  status: 'SUBMITTED' | 'CONFIRMED' | 'REJECTED';
  note?: string | null;
  submittedAt: string;
  reviewedBy?: string | null;
  reviewedAt?: string | null;
  reviewNote?: string | null;
}

export interface ShipperCodOverview {
  shipperCode: string;
  codHolding: number;
  pendingAmount: number;
  pendingOrders: { trackingCode: string; receiverName: string; codAmount: number; deliveredAt: string }[];
  activeRemittance: CodRemittance | null;
  history: CodRemittance[];
}

// ---------------- UC23: Thống kê shipper ----------------
export interface ShipperDayStat {
  date: string;
  pickups: number;
  delivered: number;
  failed: number;
  codCollected: number;
  earnings: number;
  successRate: number;
}

export interface ShipperStats {
  shipperCode: string;
  days: number;
  from: string;
  to: string;
  earningRules: Record<string, number | string>;
  today: ShipperDayStat;
  totals: { pickups: number; delivered: number; failed: number; codCollected: number; earnings: number; successRate: number; averageEarningPerDay: number };
  daily: ShipperDayStat[];
}

// ---------------- UC19/UC31: Lộ trình & vị trí ----------------
export interface GeoPoint {
  lat: number;
  lng: number;
}

export interface RouteStop extends GeoPoint {
  sequence: number;
  trackingCode: string;
  contactName: string;
  contactPhone: string;
  address: string;
  district: string;
  codAmount: number;
  legDistanceKm: number;
  cumulativeDistanceKm: number;
  etaMinutes: number;
  navigationUrl: string;
  /** EXACT = tọa độ thật từ Geocoding Service; APPROXIMATE = vị trí gần đúng trong quận */
  locationAccuracy?: 'EXACT' | 'APPROXIMATE';
}

export interface OptimizedRoute {
  type: 'delivery' | 'pickup';
  shipperCode: string;
  origin: GeoPoint & { source: 'GPS' | 'HUB'; label: string };
  stops: RouteStop[];
  /** Tọa độ bám đường bộ thực tế do OSRM trả về để vẽ trên bản đồ. */
  routePath?: GeoPoint[];
  distanceSource?: string;
  totalStops: number;
  totalDistanceKm: number;
  naiveDistanceKm: number;
  savedPercent: number;
  estimatedDurationMinutes: number;
  totalCodAmount: number;
  googleMapsUrl: string;
  algorithm: string;
}

export interface PublicShipperLocation {
  trackingCode: string;
  orderStatus: string;
  destination: GeoPoint & { district: string };
  available: boolean;
  reason?: string;
  position?: GeoPoint;
  updatedAt?: string;
  distanceKm?: number;
  etaMinutes?: number;
  distanceSource?: string;
  routePath?: GeoPoint[];
}

// ---------------- UC14: Đánh giá ----------------
export interface ShipperRatingSummary {
  shipperCode: string;
  ratingCount: number;
  averageStars: number;
  distribution: Record<string, number>;
  /** Với tài xế (ratings/me): trackingCode và customerCode luôn null để ẩn danh Shop. */
  recent: { trackingCode: string | null; customerCode: string | null; stars: number; comment?: string | null; ratedAt: string }[];
}

// ---------------- UC13/UC27: Khiếu nại ----------------
export type ComplaintType = 'LOST' | 'DAMAGED' | 'LATE' | 'COD_ISSUE' | 'OTHER';
export interface Complaint {
  complaintCode: string;
  trackingCode: string;
  customerCode: string;
  complaintType: ComplaintType;
  description: string;
  requestedAmount: number;
  maxCompensation: number;
  status: 'OPEN' | 'IN_REVIEW' | 'RESOLVED_COMPENSATED' | 'RESOLVED_REJECTED';
  compensationAmount?: number | null;
  resolutionNote?: string | null;
  handledBy?: string | null;
  settlementCode?: string | null;
  createdAt: string;
  updatedAt: string;
  resolvedAt?: string | null;
}

// ---------------- UC12/UC29: Dòng tiền & đối soát ----------------
export interface Settlement {
  settlementCode: string;
  customerCode: string;
  orderCount: number;
  totalCod: number;
  totalShippingFee: number;
  totalCompensation: number;
  netAmount: number;
  status: 'TRANSFERRED' | 'NO_PAYOUT' | 'SHOP_DEBT';
  transferRef?: string | null;
  trackingCodes: string[];
  triggeredBy: string;
  createdAt: string;
}

export interface CodSummary {
  customerCode: string;
  totalCodOrders: number;
  pendingAmount: number;
  collectedAmount: number;
  remittedAmount: number;
  settledAmount: number;
  readyOrderCount: number;
  unpaidShippingFees: number;
  pendingCompensation: number;
  estimatedNextPayout: number;
  settlements: Settlement[];
  orders: {
    trackingCode: string;
    receiverName: string;
    orderStatus: string;
    codAmount: number;
    shippingFee: number;
    codStatus: string;
    paymentStatus: string;
    settlementCode?: string | null;
  }[];
}

export interface Reconciliation {
  codAmountByStatus: Record<string, number>;
  codCountByStatus: Record<string, number>;
  readyForSettlementShops: number;
  readyForSettlementOrders: number;
  mismatchedOrders: string[];
  settlements: Settlement[];
}

// ---------------- UC28: Phí & báo cáo ----------------
export interface FeeConfig {
  version: number;
  baseFee: number;
  baseDistanceKm: number;
  distanceStepFee: number;
  baseWeightGram: number;
  weightStepGram: number;
  weightStepFee: number;
  volumetricDivisor: number;
  surchargePercent: number;
  note?: string | null;
  createdBy?: string | null;
  createdAt?: string;
}
export type FeeConfigInput = Omit<FeeConfig, 'version' | 'createdBy' | 'createdAt'> & { note: string };

export interface ReportSummary {
  from: string;
  to: string;
  totalOrders: number;
  byStatus: Record<string, number>;
  successRate: number;
  cancelRate: number;
  revenue: number;
  onlinePaidRevenue: number;
  averageFee: number;
  totalCodAmount: number;
  averageRating: number;
  ratingCount: number;
  complaints: { total: number; open: number; compensationPaid: number };
  daily: { date: string; orders: number; delivered: number; cancelled: number; revenue: number }[];
  topShops: { customerCode: string; customerName: string; orders: number; revenue: number; codAmount: number }[];
  byHub: { hubCode: string; orders: number; revenue: number }[];
  feeConfig: FeeConfig;
}

// ---------------- UC07: Mẫu hàng & tạo đơn loạt ----------------
export interface PackageTemplate {
  id: number;
  name: string;
  itemName: string;
  weightGram: number;
  lengthCm: number;
  widthCm: number;
  heightCm: number;
  codAmount?: number | null;
  note?: string | null;
  createdAt: string;
}
export type PackageTemplateInput = Omit<PackageTemplate, 'id' | 'createdAt'>;

export interface BulkRowError {
  row: number;
  field: string;
  message: string;
}

export interface BulkResult {
  dryRun: boolean;
  totalRows: number;
  validRows: number;
  errors: BulkRowError[];
  preview: {
    row: number;
    receiverName: string;
    receiverPhone: string;
    receiverDistrict: string;
    itemName: string;
    weightGram: number;
    codAmount: number;
    shippingFee: number;
    template?: string | null;
  }[];
  totalShippingFee: number;
  totalCodAmount: number;
  created: OrderItem[];
}

// ---------------- UC30: Thanh toán Sandbox ----------------
export interface CreatePaymentResult {
  txnRef: string;
  trackingCode: string;
  amount: number;
  expiresAt: string;
  paymentUrl: string;
}

export interface SandboxSignedParams {
  txnRef: string;
  amount: number;
  expire: number;
  secureHash: string;
}

export interface SandboxSession {
  provider: string;
  merchant: string;
  txnRef: string;
  trackingCode: string;
  amount: number;
  status: string;
  expiresAt: string;
  testCards: { cardNumber: string; cardHolder: string; issueDate: string; otp: string; result: string }[];
}

export interface PaymentStatus {
  txnRef: string;
  trackingCode: string;
  amount: number;
  status: 'PENDING' | 'SUCCESS' | 'FAILED' | 'CANCELLED' | 'EXPIRED';
  responseCode?: string | null;
  message?: string | null;
  bankCode?: string | null;
  cardMasked?: string | null;
  gatewayTransactionNo?: string | null;
  createdAt: string;
  expiresAt: string;
  completedAt?: string | null;
  returnUrl: string;
}

// UC26 (mở rộng) – Gợi ý / tự động gán đơn
export interface AutoAssignItem {
  trackingCode: string;
  hubCode: string;
  shipperCode: string | null;
  shipperName: string | null;
  loadBefore: number | null;
  distanceKm: number | null;
  distanceFrom: 'GPS' | 'HUB' | null;
  reason: string;
  assigned?: boolean;
  error?: string;
}

export interface AutoAssignResult {
  totalOrders: number;
  assignable: number;
  unassignable: number;
  maxActiveOrders: number;
  assigned?: number;
  items: AutoAssignItem[];
}

export interface AutoAssignSettings {
  enabled: boolean;
  maxActiveOrders: number;
  updatedBy: string | null;
  updatedAt: string | null;
  assignedNow?: number;
}

// ---------------- Mô hình ETA: đối chiếu thực tế & học lại ----------------
export type EtaDataSource = 'ORDER' | 'SIMULATED';

export interface EtaAccuracyRow {
  routeType: string;
  total: number;
  onTime: number;
  early: number;
  late: number;
  onTimeRate: number | null;
}

export interface EtaFeedbackItem {
  trackingCode: string;
  routeType: string;
  estimatedFrom: string;
  estimatedTo: string;
  deliveredAt: string;
  actualHours: number;
  outcome: 'ON_TIME' | 'EARLY' | 'LATE';
  etaSource: 'MODEL' | 'FALLBACK' | 'UNKNOWN';
  plausible: boolean;
}

export interface EtaAccuracyReport {
  source: EtaDataSource;
  overall: EtaAccuracyRow;
  byRoute: EtaAccuracyRow[];
  excludedTestOrders: number;
  notFromModel: number;
  trainableOrders: number;
  recent: EtaFeedbackItem[];
}

export interface EtaRetrainReport {
  source: EtaDataSource;
  promoted: boolean;
  version?: number;
  comparedWithVersion: number;
  trainOrders: number;
  testOrders: number;
  maeBefore: number;
  maeAfter: number;
  windowRateBefore: number;
  windowRateAfter: number;
  finishedAt: string;
}

export interface EtaRetrainStatus {
  running: boolean;
  error: string | null;
  activeVersion: number;
  history: EtaRetrainReport[];
}
