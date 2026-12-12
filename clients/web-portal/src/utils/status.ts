export const ORDER_STATUS_META: Record<
  string,
  { label: string; colorClass: string; stepIndex: number }
> = {
  CREATED: {
    label: 'Mới tạo',
    colorClass: 'bg-slate-100 text-slate-700 border-slate-200',
    stepIndex: 0,
  },
  WAITING_FOR_PICKUP: {
    label: 'Chờ lấy hàng',
    colorClass: 'bg-amber-50 text-amber-700 border-amber-200',
    stepIndex: 1,
  },
  PICKED_UP: {
    label: 'Đã lấy hàng',
    colorClass: 'bg-sky-50 text-sky-700 border-sky-200',
    stepIndex: 2,
  },
  IN_TRANSIT: {
    label: 'Đang luân chuyển',
    colorClass: 'bg-indigo-50 text-indigo-700 border-indigo-200',
    stepIndex: 3,
  },
  OUT_FOR_DELIVERY: {
    label: 'Đang đi giao',
    colorClass: 'bg-orange-50 text-orange-700 border-orange-200',
    stepIndex: 4,
  },
  DELIVERED: {
    label: 'Giao thành công',
    colorClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    stepIndex: 5,
  },
  FAILED: {
    label: 'Giao thất bại',
    colorClass: 'bg-rose-50 text-rose-700 border-rose-200',
    stepIndex: 4,
  },
  CANCELLED: {
    label: 'Đã hủy',
    colorClass: 'bg-slate-200 text-slate-600 border-slate-300 line-through',
    stepIndex: 0,
  },
};

/** UC10: Shop chỉ được hủy khi tài xế chưa lấy hàng. */
export const CANCELLABLE_STATUSES = ['CREATED', 'WAITING_FOR_PICKUP'];

/** Trạng thái dừng hành trình bất thường (hiển thị màu cảnh báo trên thanh tiến trình). */
export function isInterruptedStatus(status: string): boolean {
  return status === 'FAILED' || status === 'CANCELLED';
}

export const STATUS_STEPS = [
  { key: 'CREATED', label: 'Đã tạo đơn' },
  { key: 'WAITING_FOR_PICKUP', label: 'Chờ lấy hàng' },
  { key: 'PICKED_UP', label: 'Đã lấy hàng' },
  { key: 'IN_TRANSIT', label: 'Luân chuyển' },
  { key: 'OUT_FOR_DELIVERY', label: 'Đang giao' },
  { key: 'DELIVERED', label: 'Hoàn tất' },
];

export const ROUTE_TYPE_LABELS: Record<string, string> = {
  INTRA_PROVINCE: 'Nội tỉnh / Nội thành',
  INTRA_REGION: 'Nội miền',
  ADJACENT_REGION: 'Cận miền',
  CROSS_COUNTRY: 'Liên miền Bắc - Nam',
};

export const REGION_LABELS: Record<string, string> = {
  NAM: 'Miền Nam',
  TRUNG: 'Miền Trung & Tây Nguyên',
  BAC: 'Miền Bắc',
};

export function formatCurrency(amount: number): string {
  return `${Number(amount || 0).toLocaleString('vi-VN')} đ`;
}

export function formatDateTime(iso?: string): string {
  if (!iso) return '-';
  try {
    return new Date(iso).toLocaleString('vi-VN', {
      hour12: false,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return iso;
  }
}

export function formatIsoDateVi(isoDate?: string | null): string {
  if (!isoDate) return '';
  const parts = isoDate.slice(0, 10).split('-');
  if (parts.length !== 3) return isoDate;
  return `${parts[2]}/${parts[1]}/${parts[0]}`;
}

export function formatEtaRange(
  fromDate?: string | null,
  toDate?: string | null,
): string | null {
  if (!fromDate && !toDate) return null;
  if (fromDate && toDate) {
    return `${formatIsoDateVi(fromDate)} - ${formatIsoDateVi(toDate)}`;
  }
  return formatIsoDateVi(fromDate || toDate);
}
