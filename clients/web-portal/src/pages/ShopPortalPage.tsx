import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import {
  PlusCircle,
  Calculator,
  Printer,
  Package,
  ExternalLink,
  AlertCircle,
  CalendarClock,
  Sparkles,
  Ban,
  BookUser,
  CreditCard,
  MessageSquareWarning,
  Star,
} from 'lucide-react';
import { ApiError, getStoredUser, fdeliApi } from '../services/api';
import { Pagination, usePaged } from '../components/ui';
import {
  AddressBookEntry,
  DistrictLocation,
  EtaPredictionResult,
  FeeCalculationResult,
  OrderItem,
  OrderLabel,
} from '../types/api';
import {
  CANCELLABLE_STATUSES,
  ORDER_STATUS_META,
  REGION_LABELS,
  ROUTE_TYPE_LABELS,
  formatCurrency,
  formatDateTime,
  formatEtaRange,
} from '../utils/status';
import { ShippingLabelModal } from '../components/ShippingLabelModal';
import { ComplaintModal, RatingModal } from '../components/shop/ShopModals';
import { extApi } from '../services/extendedApi';
import type { PackageTemplate } from '../types/extended';
import { Dialog } from '../components/Dialog';

const COD_STATUS_LABEL: Record<string, string> = {
  PENDING: 'COD chờ thu',
  COLLECTED: 'Shipper đã thu',
  REMITTED: 'Đã nộp về bưu cục',
  SETTLED: 'Đã đối soát',
};
const COMPLAINABLE = ['WAITING_FOR_PICKUP', 'PICKED_UP', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED', 'FAILED'];

export function ShopPortalPage() {
  const navigate = useNavigate();
  const user = getStoredUser();

  const [locations, setLocations] = useState<DistrictLocation[]>([]);
  const [orders, setOrders] = useState<OrderItem[]>([]);
  const [feePreview, setFeePreview] = useState<FeeCalculationResult | null>(null);
  const [etaPreview, setEtaPreview] = useState<EtaPredictionResult | null>(null);
  const [activeLabel, setActiveLabel] = useState<OrderLabel | null>(null);
  const [loadingOrders, setLoadingOrders] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [cancelTarget, setCancelTarget] = useState<string | null>(null);
  const [cancelReason, setCancelReason] = useState('Khách hàng đổi ý, không mua nữa');
  const [cancelling, setCancelling] = useState(false);
  const [ratingOrder, setRatingOrder] = useState<OrderItem | null>(null);
  const [complaintOrder, setComplaintOrder] = useState<OrderItem | null>(null);
  const [payingCode, setPayingCode] = useState<string | null>(null);
  const [templates, setTemplates] = useState<PackageTemplate[]>([]);
  const [searchParams, setSearchParams] = useSearchParams();

  // UC05: sổ địa chỉ để chọn nhanh người gửi / người nhận
  const [addressBook, setAddressBook] = useState<AddressBookEntry[]>([]);
  const [senderContact, setSenderContact] = useState<{ name?: string; phone?: string }>({});
  // Địa chỉ đang chọn trong sổ địa chỉ; bỏ chọn khi người dùng sửa tay để chọn lại vẫn tự điền.
  const [picked, setPicked] = useState<{ PICKUP: string; DELIVERY: string }>({ PICKUP: '', DELIVERY: '' });
  const unpick = (type: 'PICKUP' | 'DELIVERY') => setPicked((p) => (p[type] ? { ...p, [type]: '' } : p));

  const [form, setForm] = useState({
    senderAddress: user?.defaultAddress || '120 Lê Lợi',
    senderDistrict: 'Quận 1',
    receiverName: 'Nguyễn Thị Lan',
    receiverPhone: '0909888777',
    receiverAddress: '180 Võ Văn Ngân',
    receiverDistrict: 'TP. Thủ Đức',
    itemName: 'Áo sơ mi Linen cao cấp',
    actualWeightGram: '2500',
    lengthCm: '30',
    widthCm: '20',
    heightCm: '15',
    codAmount: '500000',
    note: 'Giao giờ hành chính, cho kiểm hàng',
  });

  useEffect(() => {
    if (!user) {
      navigate('/login');
      return;
    }
    fdeliApi.getLocations().then(setLocations).catch(() => {});
    fetchOrders();
    if (user.role === 'ROLE_CUSTOMER') extApi.templates().then(setTemplates).catch(() => {});
    // UC30: quay về từ cổng thanh toán Sandbox
    const paymentResult = searchParams.get('payment');
    const txnRef = searchParams.get('txnRef');
    if (paymentResult && txnRef) {
      extApi
        .paymentStatus(txnRef)
        .then((p) =>
          p.status === 'SUCCESS'
            ? setSuccessMsg(`Thanh toán online thành công ${formatCurrency(p.amount)} cho vận đơn ${p.trackingCode} (mã GD ${p.gatewayTransactionNo}).`)
            : setErrorMsg(`Thanh toán vận đơn ${p.trackingCode} chưa thành công: ${p.message || p.status}`),
        )
        .catch(() => {})
        .finally(() => setSearchParams({}, { replace: true }));
    }
    fdeliApi
      .listAddresses()
      .then((list) => {
        setAddressBook(list);
        const pickup = list.find((a) => a.addressType === 'PICKUP' && a.isDefault);
        if (pickup) applyAddress(pickup);
      })
      .catch(() => {});
  }, []);

  const applyAddress = (a: AddressBookEntry) => {
    setPicked((p) => ({ ...p, [a.addressType === 'PICKUP' ? 'PICKUP' : 'DELIVERY']: String(a.id) }));
    if (a.addressType === 'PICKUP') {
      setSenderContact({ name: a.contactName, phone: a.contactPhone });
      setForm((f) => ({ ...f, senderAddress: a.addressLine, senderDistrict: a.district }));
    } else {
      setForm((f) => ({
        ...f,
        receiverName: a.contactName,
        receiverPhone: a.contactPhone,
        receiverAddress: a.addressLine,
        receiverDistrict: a.district,
      }));
    }
  };

  const addressPicker = (type: 'PICKUP' | 'DELIVERY') => {
    const list = addressBook.filter((a) => a.addressType === type);
    if (list.length === 0) return null;
    return (
      <div className="flex items-center gap-2 rounded-xl bg-slate-50 px-3 py-2">
        <BookUser className="h-4 w-4 shrink-0 text-spx-dark" />
        <select
          aria-label={type === 'PICKUP' ? 'Chọn địa chỉ lấy hàng từ sổ địa chỉ' : 'Chọn địa chỉ giao hàng từ sổ địa chỉ'}
          value={picked[type]}
          onChange={(e) => {
            const entry = list.find((a) => String(a.id) === e.target.value);
            if (entry) applyAddress(entry);
          }}
          className="w-full bg-transparent text-xs font-semibold text-slate-700 focus:outline-none"
        >
          <option value="" disabled>
            {type === 'PICKUP' ? 'Chọn địa chỉ lấy hàng từ sổ địa chỉ…' : 'Chọn người nhận từ sổ địa chỉ…'}
          </option>
          {list.map((a) => (
            <option key={a.id} value={a.id}>
              {a.label} — {a.contactName}, {a.addressLine}, {a.district}
              {a.isDefault ? ' (mặc định)' : ''}
            </option>
          ))}
        </select>
      </div>
    );
  };

  useEffect(() => {
    if ([form.actualWeightGram, form.lengthCm, form.widthCm, form.heightCm].some(v => Number(v) <= 0)) {
      setFeePreview(null);
      setEtaPreview(null);
      return;
    }
    const feePayload = {
      senderAddress: form.senderAddress,
      senderDistrict: form.senderDistrict,
      receiverAddress: form.receiverAddress,
      receiverDistrict: form.receiverDistrict,
      actualWeightGram: Number(form.actualWeightGram),
      lengthCm: Number(form.lengthCm),
      widthCm: Number(form.widthCm),
      heightCm: Number(form.heightCm),
    };
    const etaPayload = {
      senderDistrict: form.senderDistrict,
      receiverDistrict: form.receiverDistrict,
      actualWeightGram: Number(form.actualWeightGram),
      lengthCm: Number(form.lengthCm),
      widthCm: Number(form.widthCm),
      heightCm: Number(form.heightCm),
    };
    let cancelled = false;
    const timer = setTimeout(() => {
      fdeliApi
        .calculateFee(feePayload)
        .then((fee) => {
          if (cancelled) return;
          setFeePreview(fee);
          const etaReq = fee.distanceKm > 0 ? { ...etaPayload, distanceKm: fee.distanceKm } : etaPayload;
          return fdeliApi.predictEta(etaReq).then((eta) => !cancelled && setEtaPreview(eta));
        })
        .catch(() => {
          if (cancelled) return;
          fdeliApi.predictEta(etaPayload).then((eta) => !cancelled && setEtaPreview(eta)).catch(() => {});
        });
    }, 450);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [
    form.senderAddress,
    form.senderDistrict,
    form.receiverAddress,
    form.receiverDistrict,
    form.actualWeightGram,
    form.lengthCm,
    form.widthCm,
    form.heightCm,
  ]);

  const groupedLocations = useMemo(() => {
    if (locations.length === 0) {
      return [
        {
          region: 'NAM',
          label: 'Miền Nam',
          items: [
            { district: 'Quận 1', province: 'TP. Hồ Chí Minh', lat: 0, lng: 0, hubCode: 'HUB-Q1', hubName: '' },
            { district: 'TP. Thủ Đức', province: 'TP. Hồ Chí Minh', lat: 0, lng: 0, hubCode: 'HUB-TD', hubName: '' },
          ] as DistrictLocation[],
        },
      ];
    }
    const order = ['NAM', 'TRUNG', 'BAC'];
    return order
      .map((reg) => ({
        region: reg,
        label: REGION_LABELS[reg] || reg,
        items: locations.filter((l) => (l.region || 'NAM') === reg),
      }))
      .filter((g) => g.items.length > 0);
  }, [locations]);

  // UC30: tạo giao dịch và chuyển sang cổng thanh toán Sandbox
  const handlePayOnline = async (trackingCode: string) => {
    setErrorMsg(null);
    setPayingCode(trackingCode);
    try {
      const payment = await extApi.createPayment(trackingCode);
      window.location.href = payment.paymentUrl;
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Không tạo được giao dịch thanh toán');
      setPayingCode(null);
    }
  };

  const applyTemplate = (id: string) => {
    const t = templates.find((x) => String(x.id) === id);
    if (!t) return;
    setForm((f) => ({
      ...f,
      itemName: t.itemName,
      actualWeightGram: String(t.weightGram),
      lengthCm: String(t.lengthCm),
      widthCm: String(t.widthCm),
      heightCm: String(t.heightCm),
      codAmount: String(t.codAmount ?? f.codAmount),
      note: t.note ?? f.note,
    }));
  };

  const fetchOrders = async () => {
    setLoadingOrders(true);
    try {
      const list = await fdeliApi.getMyOrders();
      setOrders(list);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        navigate('/login');
      }
    } finally {
      setLoadingOrders(false);
    }
  };

  const handleCreateOrder = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      const created = await fdeliApi.createOrder({
        senderName: senderContact.name || user?.fullName,
        senderPhone: senderContact.phone || user?.phone,
        senderAddress: form.senderAddress,
        senderDistrict: form.senderDistrict,
        receiverName: form.receiverName,
        receiverPhone: form.receiverPhone,
        receiverAddress: form.receiverAddress,
        receiverDistrict: form.receiverDistrict,
        itemName: form.itemName,
        actualWeightGram: Number(form.actualWeightGram),
        lengthCm: Number(form.lengthCm),
        widthCm: Number(form.widthCm),
        heightCm: Number(form.heightCm),
        codAmount: Number(form.codAmount),
        note: form.note,
      });
      const etaText = formatEtaRange(created.estimatedDeliveryFrom, created.estimatedDeliveryTo);
      setSuccessMsg(
        `Tạo vận đơn thành công! Mã vận đơn: ${created.trackingCode}${etaText ? ` · Dự kiến giao: ${etaText}` : ''}`,
      );
      await fetchOrders();
      const label = await fdeliApi.getOrderLabel(created.trackingCode);
      setActiveLabel(label);
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Tạo vận đơn thất bại');
    } finally {
      setSubmitting(false);
    }
  };

  const handleCancelSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!cancelTarget) return;
    setCancelling(true);
    setErrorMsg(null);
    setSuccessMsg(null);
    try {
      await fdeliApi.cancelOrder(cancelTarget, cancelReason);
      setSuccessMsg(`Đã hủy vận đơn ${cancelTarget}. Hệ thống đã thu hồi đơn khỏi tài xế.`);
      setCancelTarget(null);
      await fetchOrders();
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Hủy vận đơn thất bại');
      setCancelTarget(null);
    } finally {
      setCancelling(false);
    }
  };

  const handleOpenLabel = async (trackingCode: string) => {
    try {
      const label = await fdeliApi.getOrderLabel(trackingCode);
      setActiveLabel(label);
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Không tải được tem vận đơn');
    }
  };

  const totalCod = orders
    .filter((o) => o.orderStatus !== 'CANCELLED')
    .reduce((sum, o) => sum + Number(o.codAmount || 0), 0);
  const [orderGroup, setOrderGroup] = useState('Tất cả');
  const groupOf = (status: string) => {
    if (['CREATED', 'WAITING_FOR_PICKUP'].includes(status)) return 'Chờ lấy';
    if (['PICKED_UP', 'IN_TRANSIT', 'OUT_FOR_DELIVERY'].includes(status)) return 'Đang vận chuyển';
    return 'Lịch sử';
  };
  const groupedOrders = orders.filter(o => orderGroup === 'Tất cả' || groupOf(o.orderStatus) === orderGroup);
  const ordersPaged = usePaged(groupedOrders, 10, orderGroup);

  return (
    <div className="mx-auto max-w-7xl px-4 py-7 sm:px-6">
      <div className="mb-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">
            Cổng Chủ Shop / Người Gửi Hàng FDeli
          </h1>
          <p className="text-sm text-slate-500">
            Tạo vận đơn toàn quốc · Tự động tính cước · Dự báo khoảng ngày giao dự kiến · In tem nhiệt A6
          </p>
        </div>
        <div className="flex items-center gap-4">
          <div className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-right shadow-sm">
            <div className="text-[11px] font-semibold text-slate-500">Tổng COD của Shop</div>
            <div className="text-base font-black text-spx-dark">{formatCurrency(totalCod)}</div>
          </div>
          <div className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-right shadow-sm">
            <div className="text-[11px] font-semibold text-slate-500">Số đơn đã tạo</div>
            <div className="text-base font-black text-slate-900">{orders.length} đơn</div>
          </div>
        </div>
      </div>

      {errorMsg && (
        <div className="mb-4 flex items-center gap-2 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-medium text-rose-800">
          <AlertCircle className="h-4 w-4 shrink-0" />
          {errorMsg}
        </div>
      )}
      {successMsg && (
        <div className="mb-4 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-semibold text-emerald-800">
          {successMsg}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Form Create Order */}
        <div className="lg:col-span-5 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
          <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
            <PlusCircle className="h-5 w-5 text-spx-dark" />
            Tạo vận đơn mới (Toàn quốc)
          </h2>

          <form onSubmit={handleCreateOrder} className="mt-4 space-y-3.5 text-sm">
            {addressBook.length === 0 && (
              <div className="text-[11px] text-slate-500">
                Mẹo: lưu địa chỉ quen trong{' '}
                <Link to="/profile" className="font-semibold text-spx-dark hover:underline">
                  Sổ địa chỉ
                </Link>{' '}
                để chọn nhanh khi tạo đơn.
              </div>
            )}
            {addressPicker('PICKUP')}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="order-sender-district" className="block text-xs font-semibold text-slate-600">
                  Khu vực lấy hàng (Shop)
                </label>
                <select
                  id="order-sender-district"
                  value={form.senderDistrict}
                  onChange={(e) => { setForm({ ...form, senderDistrict: e.target.value }); unpick('PICKUP'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs font-medium"
                >
                  {groupedLocations.map((grp) => (
                    <optgroup key={grp.region} label={grp.label}>
                      {grp.items.map((loc) => (
                        <option key={loc.district} value={loc.district}>
                          {loc.district}
                          {loc.province && !loc.district.includes(loc.province)
                            ? ` (${loc.province})`
                            : ''}
                        </option>
                      ))}
                    </optgroup>
                  ))}
                </select>
              </div>

              <div>
                <label htmlFor="order-sender-address" className="block text-xs font-semibold text-slate-600">
                  Địa chỉ lấy chi tiết
                </label>
                <input
                  id="order-sender-address"
                  type="text"
                  required
                  value={form.senderAddress}
                  onChange={(e) => { setForm({ ...form, senderAddress: e.target.value }); unpick('PICKUP'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                />
              </div>
            </div>

            {addressPicker('DELIVERY')}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="order-receiver-name" className="block text-xs font-semibold text-slate-600">
                  Tên người nhận
                </label>
                <input
                  id="order-receiver-name"
                  type="text"
                  required
                  value={form.receiverName}
                  onChange={(e) => { setForm({ ...form, receiverName: e.target.value }); unpick('DELIVERY'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                />
              </div>
              <div>
                <label htmlFor="order-receiver-phone" className="block text-xs font-semibold text-slate-600">
                  SĐT người nhận
                </label>
                <input
                  id="order-receiver-phone"
                  type="text"
                  required
                  value={form.receiverPhone}
                  onChange={(e) => { setForm({ ...form, receiverPhone: e.target.value }); unpick('DELIVERY'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                />
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="order-receiver-district" className="block text-xs font-semibold text-slate-600">
                  Khu vực / Tỉnh thành nhận
                </label>
                <select
                  id="order-receiver-district"
                  value={form.receiverDistrict}
                  onChange={(e) => { setForm({ ...form, receiverDistrict: e.target.value }); unpick('DELIVERY'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs font-medium"
                >
                  {groupedLocations.map((grp) => (
                    <optgroup key={grp.region} label={grp.label}>
                      {grp.items.map((loc) => (
                        <option key={loc.district} value={loc.district}>
                          {loc.district}
                          {loc.province && !loc.district.includes(loc.province)
                            ? ` (${loc.province})`
                            : ''}
                        </option>
                      ))}
                    </optgroup>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="order-receiver-address" className="block text-xs font-semibold text-slate-600">
                  Địa chỉ giao chi tiết
                </label>
                <input
                  id="order-receiver-address"
                  type="text"
                  required
                  value={form.receiverAddress}
                  onChange={(e) => { setForm({ ...form, receiverAddress: e.target.value }); unpick('DELIVERY'); }}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                />
              </div>
            </div>

            {templates.length > 0 && (
              <div>
                <label htmlFor="order-template" className="block text-xs font-semibold text-slate-600">Dùng mẫu hàng đã lưu</label>
                <select
                  id="order-template"
                  defaultValue=""
                  onChange={(e) => applyTemplate(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                >
                  <option value="">— Chọn mẫu hàng —</option>
                  {templates.map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.name} · {t.itemName} · {t.weightGram}g
                    </option>
                  ))}
                </select>
              </div>
            )}

            <div>
              <label htmlFor="order-item-name" className="block text-xs font-semibold text-slate-600">
                Tên hàng hóa / Kiện hàng
              </label>
              <input
                id="order-item-name"
                type="text"
                required
                value={form.itemName}
                onChange={(e) => setForm({ ...form, itemName: e.target.value })}
                className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
              />
            </div>

            <div className="grid grid-cols-4 gap-2">
              <div>
                <label htmlFor="order-actual-weight-gram" className="block text-[11px] font-semibold text-slate-600">
                  KL thực (g)
                </label>
                <input
                  id="order-actual-weight-gram"
                  type="number"
                  min={1}
                  required
                  onBlur={() => setForm(prev => ({ ...prev, actualWeightGram: prev.actualWeightGram.replace(/^0+(?=\d)/, '') }))}
                  value={form.actualWeightGram}
                  onChange={(e) =>
                    setForm({ ...form, actualWeightGram: e.target.value })
                  }
                  className="mt-1 w-full rounded-xl border border-slate-200 px-2.5 py-2 text-xs"
                />
              </div>
              <div>
                <label htmlFor="order-length-cm" className="block text-[11px] font-semibold text-slate-600">
                  Dài (cm)
                </label>
                <input
                  id="order-length-cm"
                  type="number"
                  min={1} required
                  onBlur={() => setForm(prev => ({ ...prev, lengthCm: prev.lengthCm.replace(/^0+(?=\d)/, '') }))}
                  value={form.lengthCm}
                  onChange={(e) => setForm({ ...form, lengthCm: e.target.value })}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-2.5 py-2 text-xs"
                />
              </div>
              <div>
                <label htmlFor="order-width-cm" className="block text-[11px] font-semibold text-slate-600">
                  Rộng (cm)
                </label>
                <input
                  id="order-width-cm"
                  type="number"
                  min={1} required
                  onBlur={() => setForm(prev => ({ ...prev, widthCm: prev.widthCm.replace(/^0+(?=\d)/, '') }))}
                  value={form.widthCm}
                  onChange={(e) => setForm({ ...form, widthCm: e.target.value })}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-2.5 py-2 text-xs"
                />
              </div>
              <div>
                <label htmlFor="order-height-cm" className="block text-[11px] font-semibold text-slate-600">
                  Cao (cm)
                </label>
                <input
                  id="order-height-cm"
                  type="number"
                  min={1} required
                  onBlur={() => setForm(prev => ({ ...prev, heightCm: prev.heightCm.replace(/^0+(?=\d)/, '') }))}
                  value={form.heightCm}
                  onChange={(e) => setForm({ ...form, heightCm: e.target.value })}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-2.5 py-2 text-xs"
                />
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="order-cod-amount" className="block text-xs font-semibold text-slate-600">
                  Tiền thu hộ COD (VNĐ)
                </label>
                <input
                  id="order-cod-amount"
                  type="number"
                  min={0}
                  onBlur={() => setForm(prev => ({ ...prev, codAmount: prev.codAmount.replace(/^0+(?=\d)/, '') }))}
                  value={form.codAmount}
                  onChange={(e) => setForm({ ...form, codAmount: e.target.value })}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs font-bold text-spx-dark"
                />
              </div>
              <div>
                <label htmlFor="order-note" className="block text-xs font-semibold text-slate-600">
                  Ghi chú giao hàng
                </label>
                <input
                  id="order-note"
                  type="text"
                  value={form.note}
                  onChange={(e) => setForm({ ...form, note: e.target.value })}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                />
              </div>
            </div>

            {/* Live AI ETA Delivery Date Range Card */}
            {etaPreview && (
              <div className="rounded-xl border border-emerald-200 bg-emerald-50/80 p-3.5 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-1.5 font-bold text-emerald-800">
                    <CalendarClock className="h-4 w-4 text-emerald-600" />
                    Thời gian giao hàng dự kiến
                  </span>
                  <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2 py-0.5 text-[10px] font-bold text-emerald-800">
                    <Sparkles className="h-3 w-3" />
                    {etaPreview.routeTypeLabel}
                  </span>
                </div>
                <div className="mt-1.5 text-base font-black text-emerald-950">
                  Dự kiến nhận: {etaPreview.displayRange}
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-emerald-800">
                  <span>Ước tính: ~{etaPreview.minHours}h – {etaPreview.maxHours}h</span>
                  <span>·</span>
                  <span>Luồng Hub: {etaPreview.originHubCode} → {etaPreview.destinationHubCode}</span>
                </div>
                {etaPreview.explanationFactors.length > 0 && (
                  <div className="mt-1.5 border-t border-emerald-200 pt-1.5 text-[11px] text-emerald-900">
                    <b>Vì sao?</b> {etaPreview.explanationFactors.join(' · ')}
                  </div>
                )}
              </div>
            )}

            {/* Live Fee Breakdown */}
            {feePreview && (
              <div className="rounded-xl border border-orange-200 bg-spx-light p-3.5 text-xs">
                <div className="flex items-center justify-between font-bold text-slate-900">
                  <span className="inline-flex items-center gap-1.5 text-spx-deep">
                    <Calculator className="h-4 w-4" />
                    Ước tính cước vận chuyển tự động
                  </span>
                  <span className="text-base font-black text-spx-deep">
                    {formatCurrency(feePreview.shippingFee)}
                  </span>
                </div>
                <div className="mt-2 grid grid-cols-2 gap-x-3 gap-y-1 text-[11px] text-slate-600">
                  <div>Khoảng cách: {feePreview.distanceKm} km</div>
                  <div>KL quy đổi: {feePreview.volumetricWeightGram} g</div>
                  <div>KL tính cước: {feePreview.chargeableWeightGram} g</div>
                  <div className="whitespace-nowrap">
                    Phí: {formatCurrency(feePreview.baseFee)} +{' '}
                    {formatCurrency(
                      feePreview.distanceSurcharge + feePreview.weightSurcharge,
                    )}
                  </div>
                </div>
              </div>
            )}
            {feePreview?.warnings?.map((w) => (
              <p key={w} role="status" className="rounded-xl border border-amber-300 bg-amber-50 px-3.5 py-2.5 text-xs font-semibold text-amber-900">
                {w}
              </p>
            ))}

            <button
              type="submit"
              disabled={submitting}
              className="w-full rounded-xl bg-spx-dark py-2.5 text-sm font-bold text-white shadow-sm hover:bg-spx-deep transition disabled:opacity-60"
            >
              {submitting ? 'Đang tạo vận đơn...' : 'Tạo Vận Đơn & Sinh Tem A6'}
            </button>
          </form>
        </div>

        {/* Orders List */}
        <div className="lg:col-span-7 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
              <Package className="h-5 w-5 text-spx-dark" />
              Danh sách vận đơn đã gửi
            </h2>
            <button
              onClick={fetchOrders}
              className="rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-600 hover:bg-slate-50"
            >
              Làm mới
            </button>
          </div>

          {<div className="flex flex-wrap gap-2 my-3">{['Tất cả', 'Chờ lấy', 'Đang vận chuyển', 'Lịch sử'].map(group => (
            <button key={group} aria-pressed={group === orderGroup} onClick={() => setOrderGroup(group)}
              className={`rounded-lg border px-2 py-1 text-xs ${group === orderGroup ? 'bg-slate-900 text-white' : ''}`}>{group}</button>
          ))}</div>}
          {loadingOrders ? (
            <div className="py-10 text-center text-sm text-slate-500">Đang tải đơn hàng...</div>
          ) : groupedOrders.length === 0 ? (
            <div className="py-10 text-center text-sm text-slate-500">
              Chưa có vận đơn trong mục này.
            </div>
          ) : (
            <div className="mt-4 overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-200 text-[11px] font-bold uppercase text-slate-500">
                    <th className="py-2.5 pr-3">Mã vận đơn</th>
                    <th className="py-2.5 pr-3">Người nhận &amp; Tuyến</th>
                    <th className="py-2.5 pr-3">Cước / COD</th>
                    <th className="py-2.5 pr-3">Trạng thái</th>
                    <th className="py-2.5 text-right">Thao tác</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {ordersPaged.pageItems.map((order) => {
                    const meta =
                      ORDER_STATUS_META[order.orderStatus] || ORDER_STATUS_META.CREATED;
                    const etaRange = formatEtaRange(
                      order.estimatedDeliveryFrom,
                      order.estimatedDeliveryTo,
                    );
                    return (
                      <tr key={order.trackingCode} className="hover:bg-slate-50/70">
                        <td className="py-3 pr-3 align-top">
                          <div className="font-mono font-bold text-slate-900">
                            {order.trackingCode}
                          </div>
                          <div className="text-[11px] text-slate-500">
                            {formatDateTime(order.createdAt)}
                          </div>
                        </td>
                        <td className="py-3 pr-3 align-top">
                          <div className="font-semibold text-slate-800">
                            {order.receiverName} ({order.receiverPhone})
                          </div>
                          <div className="text-[11px] text-slate-500">
                            {order.senderDistrict} → {order.receiverDistrict} · {order.itemName}
                          </div>
                          {etaRange && (
                            <div className="mt-1 inline-flex items-center gap-1 rounded bg-emerald-50 px-2 py-0.5 text-[10px] font-bold text-emerald-700">
                              <CalendarClock className="h-3 w-3" />
                              Dự kiến giao: {etaRange}
                              {order.routeType && ROUTE_TYPE_LABELS[order.routeType]
                                ? ` (${ROUTE_TYPE_LABELS[order.routeType]})`
                                : ''}
                            </div>
                          )}
                        </td>
                        <td className="py-3 pr-3 align-top whitespace-nowrap">
                          <div className="font-semibold text-slate-800">
                            Phí: {formatCurrency(order.shippingFee)}
                          </div>
                          <div className="font-bold text-spx-dark">
                            COD: {formatCurrency(order.codAmount)}
                          </div>
                          {order.codAmount > 0 && order.codStatus && COD_STATUS_LABEL[order.codStatus] && (
                            <div className="text-[10px] text-slate-500">{COD_STATUS_LABEL[order.codStatus]}</div>
                          )}
                          {order.paymentStatus === 'PAID' && (
                            <span className="mt-0.5 inline-block rounded-full bg-emerald-100 px-1.5 py-0.5 text-[10px] font-bold text-emerald-700">
                              Đã TT online
                            </span>
                          )}
                        </td>
                        <td className="py-3 pr-3 align-top whitespace-nowrap">
                          <span
                            className={`inline-block whitespace-nowrap rounded-full border px-2.5 py-0.5 text-[10px] font-bold ${meta.colorClass}`}
                          >
                            {meta.label}
                          </span>
                          {order.orderStatus === 'CANCELLED' && order.cancelReason && (
                            <div
                              className="mt-1 max-w-[160px] whitespace-normal text-[10px] text-slate-500"
                              title={order.cancelReason}
                            >
                              Lý do: {order.cancelReason}
                            </div>
                          )}
                        </td>
                        <td className="w-[210px] min-w-[210px] py-3 text-right align-top">
                          <div className="flex flex-wrap items-center justify-end gap-1.5">
                            <button
                              onClick={() => handleOpenLabel(order.trackingCode)}
                              className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-slate-200 px-2.5 py-1 text-[11px] font-semibold text-slate-700 hover:border-spx-orange hover:text-spx-dark"
                            >
                              <Printer className="h-3.5 w-3.5" />
                              Tem A6
                            </button>
                            <Link
                              to={`/track?code=${order.trackingCode}`}
                              className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg bg-slate-100 px-2.5 py-1 text-[11px] font-semibold text-slate-700 hover:bg-slate-200"
                            >
                              <ExternalLink className="h-3 w-3" />
                              Hành trình
                            </Link>
                            {order.paymentStatus !== 'PAID' && order.orderStatus !== 'CANCELLED' && !order.settlementCode && (
                              <button
                                onClick={() => handlePayOnline(order.trackingCode)}
                                disabled={payingCode === order.trackingCode}
                                title="Thanh toán cước online qua cổng Sandbox"
                                className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-sky-200 px-2.5 py-1 text-[11px] font-semibold text-sky-700 hover:bg-sky-50 disabled:opacity-50"
                              >
                                <CreditCard className="h-3 w-3" />
                                Thanh toán
                              </button>
                            )}
                            {order.orderStatus === 'DELIVERED' && order.assignedShipperCode && (
                              order.ratingStars ? (
                                <span className="inline-flex items-center gap-0.5 text-[11px] font-bold text-amber-700" title={order.ratingComment || ''}>
                                  {order.ratingStars}<Star className="h-3 w-3 fill-amber-400" />
                                </span>
                              ) : (
                                <button
                                  onClick={() => setRatingOrder(order)}
                                  className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-amber-200 px-2.5 py-1 text-[11px] font-semibold text-amber-700 hover:bg-amber-50"
                                >
                                  <Star className="h-3 w-3" />
                                  Đánh giá
                                </button>
                              )
                            )}
                            {COMPLAINABLE.includes(order.orderStatus) && (
                              <button
                                onClick={() => setComplaintOrder(order)}
                                title="Khiếu nại / yêu cầu bồi thường"
                                className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-slate-200 px-2 py-1 text-[11px] font-semibold text-slate-600 hover:bg-slate-50"
                              >
                                <MessageSquareWarning className="h-3 w-3" />
                              </button>
                            )}
                            {CANCELLABLE_STATUSES.includes(order.orderStatus) && (
                              <button
                                onClick={() => setCancelTarget(order.trackingCode)}
                                className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-rose-200 px-2.5 py-1 text-[11px] font-semibold text-rose-600 hover:bg-rose-50"
                              >
                                <Ban className="h-3 w-3" />
                                Hủy đơn
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
              <Pagination {...ordersPaged} onChange={ordersPaged.setPage} />
            </div>
          )}
        </div>
      </div>

      <ShippingLabelModal label={activeLabel} onClose={() => setActiveLabel(null)} />

      {ratingOrder && (
        <RatingModal
          order={ratingOrder}
          onClose={() => setRatingOrder(null)}
          onDone={(text) => {
            setRatingOrder(null);
            setSuccessMsg(text);
            fetchOrders();
          }}
        />
      )}
      {complaintOrder && (
        <ComplaintModal
          order={complaintOrder}
          onClose={() => setComplaintOrder(null)}
          onDone={(text) => {
            setComplaintOrder(null);
            setSuccessMsg(text);
          }}
        />
      )}

      {/* UC10: Cancel order confirmation */}
      {cancelTarget && (
        <Dialog label={`Hủy vận đơn ${cancelTarget}`} onClose={() => setCancelTarget(null)} className="bg-slate-900/60">
          <form
            onSubmit={handleCancelSubmit}
            className="w-full max-w-md space-y-3 rounded-2xl bg-white p-5 shadow-xl"
          >
            <h3 className="flex items-center gap-2 text-sm font-bold text-slate-900">
              <Ban className="h-4 w-4 text-rose-600" />
              Hủy vận đơn {cancelTarget}
            </h3>
            <p className="text-xs text-slate-500">
              Chỉ hủy được khi tài xế chưa lấy hàng. Nếu đơn đã được gán tài xế, hệ thống sẽ tự
              thu hồi đơn khỏi danh sách lấy hàng của tài xế.
            </p>
            <label htmlFor="order-cancel-reason" className="block text-xs font-semibold text-slate-600">Lý do hủy</label>
            <textarea
              id="order-cancel-reason"
              rows={3}
              maxLength={255}
              value={cancelReason}
              onChange={(e) => setCancelReason(e.target.value)}
              className="w-full rounded-xl border border-slate-200 p-2.5 text-xs"
            />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setCancelTarget(null)}
                className="rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-semibold"
              >
                Không hủy
              </button>
              <button
                type="submit"
                disabled={cancelling}
                className="rounded-lg bg-rose-600 px-4 py-1.5 text-xs font-bold text-white disabled:opacity-60"
              >
                {cancelling ? 'Đang hủy...' : 'Xác nhận hủy đơn'}
              </button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}

