export interface StandardResponse<T> {
  status: number;
  message: string;
  data: T;
}

export type UserRole = 'ROLE_CUSTOMER' | 'ROLE_SHIPPER' | 'ROLE_ADMIN';

export interface UserInfo {
  id: number;
  userCode: string;
  fullName: string;
  phone: string;
  email?: string;
  role: UserRole;
  hubCode?: string | null;
  defaultAddress?: string | null;
  active?: boolean;
  lockReason?: string | null;
  approvalStatus?: 'PENDING' | 'APPROVED' | 'REJECTED';
  approvalNote?: string | null;
  createdAt?: string;
}

export interface ForgotPasswordResult {
  maskedPhone: string;
  deliveryChannel: string;
  expiresInSeconds: number;
  maxAttempts: number;
  demoOtp?: string | null;
}

export type AddressType = 'PICKUP' | 'DELIVERY';

export interface AddressBookEntry {
  id: number;
  addressType: AddressType;
  label: string;
  contactName: string;
  contactPhone: string;
  addressLine: string;
  district: string;
  isDefault: boolean;
}

export interface AddressInput {
  addressType: AddressType;
  label: string;
  contactName: string;
  contactPhone: string;
  addressLine: string;
  district: string;
  isDefault?: boolean;
}

export interface AuthData {
  /** null khi Shipper vừa đăng ký và đang chờ Admin duyệt (UC24). */
  accessToken: string | null;
  tokenType: string;
  expiresInMs: number;
  user: UserInfo;
}

export interface DistrictLocation {
  district: string;
  lat: number;
  lng: number;
  hubCode: string;
  hubName: string;
}

export interface FeeCalculationResult {
  distanceKm: number;
  actualWeightGram: number;
  volumetricWeightGram: number;
  chargeableWeightGram: number;
  baseFee: number;
  distanceSurcharge: number;
  weightSurcharge: number;
  shippingFee: number;
  surchargeFee?: number;
  feeConfigVersion?: number;
  originHubCode: string;
  destinationHubCode: string;
}

export interface OrderItem {
  id: number;
  trackingCode: string;
  customerCode: string;
  customerName: string;
  senderName: string;
  senderPhone: string;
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
  volumetricWeightGram: number;
  chargeableWeightGram: number;
  distanceKm: number;
  shippingFee: number;
  codAmount: number;
  note?: string;
  hubCode: string;
  assignedShipperCode?: string | null;
  orderStatus: string;
  deliveryAttempts: number;
  failReason?: string | null;
  cancelReason?: string | null;
  cancelledBy?: string | null;
  cancelledAt?: string | null;
  ratingStars?: number | null;
  ratingComment?: string | null;
  codStatus?: 'NONE' | 'PENDING' | 'COLLECTED' | 'REMITTED' | 'SETTLED' | string;
  settlementCode?: string | null;
  paymentStatus?: 'PAID' | 'UNPAID' | string;
  paymentMethod?: string | null;
  paidAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface OrderLabel {
  trackingCode: string;
  barcodeFormat: string;
  barcodeValue: string;
  qrTrackingUrl: string;
  paperSizeMm: string;
  hubCode: string;
  senderName: string;
  senderPhone: string;
  senderAddress: string;
  receiverName: string;
  receiverPhone: string;
  receiverAddress: string;
  itemName: string;
  chargeableWeightGram: number;
  codAmount: number;
  shippingFee: number;
  note?: string | null;
  orderStatus: string;
  createdAt: string;
}

export interface DispatchOrder {
  trackingCode: string;
  customerCode: string;
  senderName: string;
  senderPhone: string;
  senderAddress: string;
  senderDistrict: string;
  receiverName: string;
  receiverPhone: string;
  receiverAddress: string;
  receiverDistrict: string;
  itemName: string;
  shippingFee: number;
  codAmount: number;
  hubCode: string;
  assignedShipperCode?: string | null;
  assignedShipperName?: string | null;
  orderStatus: string;
  deliveryAttempts: number;
  failReason?: string | null;
  proofImageUrl?: string | null;
  receiverSignature?: string | null;
  codCollected?: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ShipperProfile {
  shipperCode: string;
  fullName: string;
  phone: string;
  hubCode: string;
  vehiclePlate: string;
  isOnline: boolean;
  activeOrdersCount: number;
  codHolding: number;
}

export interface HubInfo {
  hubCode: string;
  hubName: string;
  district: string;
  address: string;
  lat?: number;
  lng?: number;
  shipperCount?: number;
  onlineShippers?: number;
  activeOrders?: number;
}

export interface DispatchDashboardData {
  summary: {
    totalOrders: number;
    byStatus: Record<string, number>;
    totalCodAmount: number;
    onlineShippers: number;
    totalShippers: number;
  };
  orders: DispatchOrder[];
  shippers: ShipperProfile[];
  hubs: HubInfo[];
}

export interface TrackingTimelineItem {
  eventId: string;
  status: string;
  title: string;
  description: string;
  location: string;
  actorCode: string;
  hubCode?: string | null;
  occurredAt: string;
}

export interface TrackingReadModel {
  trackingCode: string;
  customerCode: string;
  senderName: string;
  senderDistrict: string;
  receiverName: string;
  receiverDistrict: string;
  receiverPhone?: string | null;
  itemName: string;
  codAmount: number;
  shippingFee: number;
  currentStatus: string;
  hubCode: string;
  assignedShipperCode?: string | null;
  assignedShipperName?: string | null;
  deliveryAttempts: number;
  failReason?: string | null;
  proofImageUrl?: string | null;
  receiverSignature?: string | null;
  timeline: TrackingTimelineItem[];
  createdAt: string;
  updatedAt: string;
  /** FULL: chủ đơn / tài xế được gán / Admin; PUBLIC: bản rút gọn cho người khác */
  detailLevel?: 'FULL' | 'PUBLIC';
}
