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
  PENDING: 'COD chá» thu',
  COLLECTED: 'Shipper Ä‘Ã£ thu',
  REMITTED: 'ÄÃ£ ná»™p vá» bÆ°u cá»¥c',
  SETTLED: 'ÄÃ£ Ä‘á»‘i soÃ¡t',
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
  const [cancelReason, setCancelReason] = useState('KhÃ¡ch hÃ ng Ä‘á»•i Ã½, khÃ´ng mua ná»¯a');
  const [cancelling, setCancelling] = useState(false);
  const [ratingOrder, setRatingOrder] = useState<OrderItem | null>(null);
  const [complaintOrder, setComplaintOrder] = useState<OrderItem | null>(null);
  const [payingCode, setPayingCode] = useState<string | null>(null);
  const [templates, setTemplates] = useState<PackageTemplate[]>([]);
  const [searchParams, setSearchParams] = useSearchParams();

  // UC05: sá»• Ä‘á»‹a chá»‰ Ä‘á»ƒ chá»n nhanh ngÆ°á»i gá»­i / ngÆ°á»i nháº­n
  const [addressBook, setAddressBook] = useState<AddressBookEntry[]>([]);
  const [senderContact, setSenderContact] = useState<{ name?: string; phone?: string }>({});
  // Äá»‹a chá»‰ Ä‘ang chá»n trong sá»• Ä‘á»‹a chá»‰; bá» chá»n khi ngÆ°á»i dÃ¹ng sá»­a tay Ä‘á»ƒ chá»n láº¡i váº«n tá»± Ä‘iá»n.
  const [picked, setPicked] = useState<{ PICKUP: string; DELIVERY: string }>({ PICKUP: '', DELIVERY: '' });
  const unpick = (type: 'PICKUP' | 'DELIVERY') => setPicked((p) => (p[type] ? { ...p, [type]: '' } : p));

  const [form, setForm] = useState({
    senderAddress: user?.defaultAddress || '120 LÃª Lá»£i',
    senderDistrict: 'Quáº­n 1',
    receiverName: 'Nguyá»…n Thá»‹ Lan',
    receiverPhone: '0909888777',
    receiverAddress: '180 VÃµ VÄƒn NgÃ¢n',
    receiverDistrict: 'TP. Thá»§ Äá»©c',
    itemName: 'Ão sÆ¡ mi Linen cao cáº¥p',
    actualWeightGram: '2500',
    lengthCm: '30',
    widthCm: '20',
    heightCm: '15',
    codAmount: '500000',
    note: 'Giao giá» hÃ nh chÃ­nh, cho kiá»ƒm hÃ ng',
  });

  useEffect(() => {
    if (!user) {
      navigate('/login');
      return;
    }
    fdeliApi.getLocations().then(setLocations).catch(() => {});
    fetchOrders();
    if (user.role === 'ROLE_CUSTOMER') extApi.templates().then(setTemplates).catch(() => {});
    // UC30: quay vá» tá»« cá»•ng thanh toÃ¡n Sandbox
    const paymentResult = searchParams.get('payment');
    const txnRef = searchParams.get('txnRef');
    if (paymentResult && txnRef) {
      extApi
        .paymentStatus(txnRef)
        .then((p) =>
          p.status === 'SUCCESS'
            ? setSuccessMsg(`Thanh toÃ¡n online thÃ nh cÃ´ng ${formatCurrency(p.amount)} cho váº­n Ä‘Æ¡n ${p.trackingCode} (mÃ£ GD ${p.gatewayTransactionNo}).`)
            : setErrorMsg(`Thanh toÃ¡n váº­n Ä‘Æ¡n ${p.trackingCode} chÆ°a thÃ nh cÃ´ng: ${p.message || p.status}`),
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
          aria-label={type === 'PICKUP' ? 'Chá»n Ä‘á»‹a chá»‰ láº¥y hÃ ng tá»« sá»• Ä‘á»‹a chá»‰' : 'Chá»n Ä‘á»‹a chá»‰ giao hÃ ng tá»« sá»• Ä‘á»‹a chá»‰'}
          value={picked[type]}
          onChange={(e) => {
            const entry = list.find((a) => String(a.id) === e.target.value);
            if (entry) applyAddress(entry);
          }}
          className="w-full bg-transparent text-xs font-semibold text-slate-700 focus:outline-none"
        >
          <option value="" disabled>
            {type === 'PICKUP' ? 'Chá»n Ä‘á»‹a chá»‰ láº¥y hÃ ng tá»« sá»• Ä‘á»‹a chá»‰â€¦' : 'Chá»n ngÆ°á»i nháº­n tá»« sá»• Ä‘á»‹a chá»‰â€¦'}
          </option>
          {list.map((a) => (
            <option key={a.id} value={a.id}>
              {a.label} â€” {a.contactName}, {a.addressLine}, {a.district}
              {a.isDefault ? ' (máº·c Ä‘á»‹nh)' : ''}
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
    const payload = {
      senderDistrict: form.senderDistrict,
      receiverDistrict: form.receiverDistrict,
      senderAddress: form.senderAddress,
      receiverAddress: form.receiverAddress,
      actualWeightGram: Number(form.actualWeightGram),
      lengthCm: Number(form.lengthCm),
      widthCm: Number(form.widthCm),
      heightCm: Number(form.heightCm),
    };
    const timer = setTimeout(() => {
      fdeliApi.calculateFee(payload).then(setFeePreview).catch(() => {});
      fdeliApi.predictEta(payload).then(setEtaPreview).catch(() => {});
    }, 900);
    return () => clearTimeout(timer);
  }, [
    form.senderDistrict,
    form.receiverDistrict,
    form.senderAddress,
    form.receiverAddress,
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
          label: 'Miá»n Nam',
          items: [
            { district: 'Quáº­n 1', province: 'TP. Há»“ ChÃ­ Minh', lat: 0, lng: 0, hubCode: 'HUB-Q1', hubName: '' },
            { district: 'TP. Thá»§ Äá»©c', province: 'TP. Há»“ ChÃ­ Minh', lat: 0, lng: 0, hubCode: 'HUB-TD', hubName: '' },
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

  // UC30: táº¡o giao dá»‹ch vÃ  chuyá»ƒn sang cá»•ng thanh toÃ¡n Sandbox
  const handlePayOnline = async (trackingCode: string) => {
    setErrorMsg(null);
    setPayingCode(trackingCode);
    try {
      const payment = await extApi.createPayment(trackingCode);
      window.location.href = payment.paymentUrl;
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'KhÃ´ng táº¡o Ä‘Æ°á»£c giao dá»‹ch thanh toÃ¡n');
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
        `Táº¡o váº­n Ä‘Æ¡n thÃ nh cÃ´ng! MÃ£ váº­n Ä‘Æ¡n: ${created.trackingCode}${etaText ? ` Â· Dá»± kiáº¿n giao: ${etaText}` : ''}`,
      );
      await fetchOrders();
      const label = await fdeliApi.getOrderLabel(created.trackingCode);
      setActiveLabel(label);
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Táº¡o váº­n Ä‘Æ¡n tháº¥t báº¡i');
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
      setSuccessMsg(`ÄÃ£ há»§y váº­n Ä‘Æ¡n ${cancelTarget}. Há»‡ thá»‘ng Ä‘Ã£ thu há»“i Ä‘Æ¡n khá»i tÃ i xáº¿.`);
      setCancelTarget(null);
      await fetchOrders();
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Há»§y váº­n Ä‘Æ¡n tháº¥t báº¡i');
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
      setErrorMsg(err instanceof ApiError ? err.message : 'KhÃ´ng táº£i Ä‘Æ°á»£c tem váº­n Ä‘Æ¡n');
    }
  };

  const totalCod = orders
    .filter((o) => o.orderStatus !== 'CANCELLED')
    .reduce((sum, o) => sum + Number(o.codAmount || 0), 0);
  const [orderGroup, setOrderGroup] = useState('Táº¥t cáº£');
  const groupOf = (status: string) => {
    if (['CREATED', 'WAITING_FOR_PICKUP'].includes(status)) return 'Chá» láº¥y';
    if (['PICKED_UP', 'IN_TRANSIT', 'OUT_FOR_DELIVERY'].includes(status)) return 'Äang váº­n chuyá»ƒn';
    return 'Lá»‹ch sá»­';
  };
  const groupedOrders = orders.filter(o => orderGroup === 'Táº¥t cáº£' || groupOf(o.orderStatus) === orderGroup);
  const ordersPaged = usePaged(groupedOrders, 10, orderGroup);

  return (
    <div className="mx-auto max-w-7xl px-4 py-7 sm:px-6">
      <div className="mb-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">
            Cá»•ng Chá»§ Shop / NgÆ°á»i Gá»­i HÃ ng FDeli
          </h1>
          <p className="text-sm text-slate-500">
            Táº¡o váº­n Ä‘Æ¡n toÃ n quá»‘c Â· Tá»± Ä‘á»™ng tÃ­nh cÆ°á»›c Â· Dá»± bÃ¡o khoáº£ng ngÃ y giao dá»± kiáº¿n Â· In tem nhiá»‡t A6
          </p>
        </div>
        <div className="flex items-center gap-4">
          <div className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-right shadow-sm">
            <div className="text-[11px] font-semibold text-slate-500">Tá»•ng COD cá»§a Shop</div>
            <div className="text-base font-black text-spx-dark">{formatCurrency(totalCod)}</div>
          </div>
          <div className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-right shadow-sm">
            <div className="text-[11px] font-semibold text-slate-500">Sá»‘ Ä‘Æ¡n Ä‘Ã£ táº¡o</div>
            <div className="text-base font-black text-slate-900">{orders.length} Ä‘Æ¡n</div>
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
            Táº¡o váº­n Ä‘Æ¡n má»›i (ToÃ n quá»‘c)
          </h2>

          <form onSubmit={handleCreateOrder} className="mt-4 space-y-3.5 text-sm">
            {addressBook.length === 0 && (
              <div className="text-[11px] text-slate-500">
                Máº¹o: lÆ°u Ä‘á»‹a chá»‰ quen trong{' '}
                <Link to="/profile" className="font-semibold text-spx-dark hover:underline">
                  Sá»• Ä‘á»‹a chá»‰
                </Link>{' '}
                Ä‘á»ƒ chá»n nhanh khi táº¡o Ä‘Æ¡n.
              </div>
            )}
            {addressPicker('PICKUP')}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="order-sender-district" className="block text-xs font-semibold text-slate-600">
                  Khu vá»±c láº¥y hÃ ng (Shop)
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
                  Äá»‹a chá»‰ láº¥y chi tiáº¿t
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
                  TÃªn ngÆ°á»i nháº­n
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
                  SÄT ngÆ°á»i nháº­n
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
                  Khu vá»±c / Tá»‰nh thÃ nh nháº­n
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
                  Äá»‹a chá»‰ giao chi tiáº¿t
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
                <label htmlFor="order-template" className="block text-xs font-semibold text-slate-600">DÃ¹ng máº«u hÃ ng Ä‘Ã£ lÆ°u</label>
                <select
                  id="order-template"
                  defaultValue=""
                  onChange={(e) => applyTemplate(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-xs"
                >
                  <option value="">â€” Chá»n máº«u hÃ ng â€”</option>
                  {templates.map((t) => (
                    <option key={t.id} value={t.id}>
                      {t.name} Â· {t.itemName} Â· {t.weightGram}g
                    </option>
                  ))}
                </select>
              </div>
            )}

            <div>
              <label htmlFor="order-item-name" className="block text-xs font-semibold text-slate-600">
                TÃªn hÃ ng hÃ³a / Kiá»‡n hÃ ng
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
                  KL thá»±c (g)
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
                  DÃ i (cm)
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
                  Rá»™ng (cm)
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
                  Tiá»n thu há»™ COD (VNÄ)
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
                  Ghi chÃº giao hÃ ng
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
                    Thá»i gian giao hÃ ng dá»± kiáº¿n
                  </span>
                  <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2 py-0.5 text-[10px] font-bold text-emerald-800">
                    <Sparkles className="h-3 w-3" />
                    {etaPreview.routeTypeLabel}
                  </span>
                </div>
                <div className="mt-1.5 text-base font-black text-emerald-950">
                  Dá»± kiáº¿n nháº­n: {etaPreview.displayRange}
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-emerald-800">
                  <span>Æ¯á»›c tÃ­nh: ~{etaPreview.minHours}h â€“ {etaPreview.maxHours}h</span>
                  <span>Â·</span>
                  <span>Luá»“ng Hub: {etaPreview.originHubCode} â†’ {etaPreview.destinationHubCode}</span>
                </div>
              </div>
            )}

            {/* Live Fee Breakdown */}
            {feePreview && (
              <div className="rounded-xl border border-orange-200 bg-spx-light p-3.5 text-xs">
                <div className="flex items-center justify-between font-bold text-slate-900">
                  <span className="inline-flex items-center gap-1.5 text-spx-deep">
                    <Calculator className="h-4 w-4" />
                    Æ¯á»›c tÃ­nh cÆ°á»›c váº­n chuyá»ƒn tá»± Ä‘á»™ng
                  </span>
                  <span className="text-base font-black text-spx-deep">
                    {formatCurrency(feePreview.shippingFee)}
                  </span>
                </div>
                <div className="mt-2 grid grid-cols-2 gap-x-3 gap-y-1 text-[11px] text-slate-600">
                  <div>Khoảng cách: {feePreview.distanceKm.toFixed(1)} km ({feePreview.distanceSource === 'OSRM_OPENSTREETMAP' ? 'ước tính theo đường bộ OSM' : 'ước tính theo quận'})</div>
                  <div>KL quy Ä‘á»•i: {feePreview.volumetricWeightGram} g</div>
                  <div>KL tÃ­nh cÆ°á»›c: {feePreview.chargeableWeightGram} g</div>
                  <div className="whitespace-nowrap">
                    PhÃ­: {formatCurrency(feePreview.baseFee)} +{' '}
                    {formatCurrency(
                      feePreview.distanceSurcharge + feePreview.weightSurcharge,
                    )}
                  </div>
                </div>
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="w-full rounded-xl bg-spx-dark py-2.5 text-sm font-bold text-white shadow-sm hover:bg-spx-deep transition disabled:opacity-60"
            >
              {submitting ? 'Äang táº¡o váº­n Ä‘Æ¡n...' : 'Táº¡o Váº­n ÄÆ¡n & Sinh Tem A6'}
            </button>
          </form>
        </div>

        {/* Orders List */}
        <div className="lg:col-span-7 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
              <Package className="h-5 w-5 text-spx-dark" />
              Danh sÃ¡ch váº­n Ä‘Æ¡n Ä‘Ã£ gá»­i
            </h2>
            <button
              onClick={fetchOrders}
              className="rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-semibold text-slate-600 hover:bg-slate-50"
            >
              LÃ m má»›i
            </button>
          </div>

          {<div className="flex flex-wrap gap-2 my-3">{['Táº¥t cáº£', 'Chá» láº¥y', 'Äang váº­n chuyá»ƒn', 'Lá»‹ch sá»­'].map(group => (
            <button key={group} aria-pressed={group === orderGroup} onClick={() => setOrderGroup(group)}
              className={`rounded-lg border px-2 py-1 text-xs ${group === orderGroup ? 'bg-slate-900 text-white' : ''}`}>{group}</button>
          ))}</div>}
          {loadingOrders ? (
            <div className="py-10 text-center text-sm text-slate-500">Äang táº£i Ä‘Æ¡n hÃ ng...</div>
          ) : groupedOrders.length === 0 ? (
            <div className="py-10 text-center text-sm text-slate-500">
              ChÆ°a cÃ³ váº­n Ä‘Æ¡n trong má»¥c nÃ y.
            </div>
          ) : (
            <div className="mt-4 overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-200 text-[11px] font-bold uppercase text-slate-500">
                    <th className="py-2.5 pr-3">MÃ£ váº­n Ä‘Æ¡n</th>
                    <th className="py-2.5 pr-3">NgÆ°á»i nháº­n &amp; Tuyáº¿n</th>
                    <th className="py-2.5 pr-3">CÆ°á»›c / COD</th>
                    <th className="py-2.5 pr-3">Tráº¡ng thÃ¡i</th>
                    <th className="py-2.5 text-right">Thao tÃ¡c</th>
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
                            {order.senderDistrict} â†’ {order.receiverDistrict} Â· {order.itemName}
                          </div>
                          {etaRange && (
                            <div className="mt-1 inline-flex items-center gap-1 rounded bg-emerald-50 px-2 py-0.5 text-[10px] font-bold text-emerald-700">
                              <CalendarClock className="h-3 w-3" />
                              Dá»± kiáº¿n giao: {etaRange}
                              {order.routeType && ROUTE_TYPE_LABELS[order.routeType]
                                ? ` (${ROUTE_TYPE_LABELS[order.routeType]})`
                                : ''}
                            </div>
                          )}
                        </td>
                        <td className="py-3 pr-3 align-top whitespace-nowrap">
                          <div className="font-semibold text-slate-800">
                            PhÃ­: {formatCurrency(order.shippingFee)}
                          </div>
                          <div className="font-bold text-spx-dark">
                            COD: {formatCurrency(order.codAmount)}
                          </div>
                          {order.codAmount > 0 && order.codStatus && COD_STATUS_LABEL[order.codStatus] && (
                            <div className="text-[10px] text-slate-500">{COD_STATUS_LABEL[order.codStatus]}</div>
                          )}
                          {order.paymentStatus === 'PAID' && (
                            <span className="mt-0.5 inline-block rounded-full bg-emerald-100 px-1.5 py-0.5 text-[10px] font-bold text-emerald-700">
                              ÄÃ£ TT online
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
                              LÃ½ do: {order.cancelReason}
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
                              HÃ nh trÃ¬nh
                            </Link>
                            {order.paymentStatus !== 'PAID' && order.orderStatus !== 'CANCELLED' && !order.settlementCode && (
                              <button
                                onClick={() => handlePayOnline(order.trackingCode)}
                                disabled={payingCode === order.trackingCode}
                                title="Thanh toÃ¡n cÆ°á»›c online qua cá»•ng Sandbox"
                                className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-sky-200 px-2.5 py-1 text-[11px] font-semibold text-sky-700 hover:bg-sky-50 disabled:opacity-50"
                              >
                                <CreditCard className="h-3 w-3" />
                                Thanh toÃ¡n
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
                                  ÄÃ¡nh giÃ¡
                                </button>
                              )
                            )}
                            {COMPLAINABLE.includes(order.orderStatus) && (
                              <button
                                onClick={() => setComplaintOrder(order)}
                                title="Khiáº¿u náº¡i / yÃªu cáº§u bá»“i thÆ°á»ng"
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
                                Há»§y Ä‘Æ¡n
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
        <Dialog label={`Há»§y váº­n Ä‘Æ¡n ${cancelTarget}`} onClose={() => setCancelTarget(null)} className="bg-slate-900/60">
          <form
            onSubmit={handleCancelSubmit}
            className="w-full max-w-md space-y-3 rounded-2xl bg-white p-5 shadow-xl"
          >
            <h3 className="flex items-center gap-2 text-sm font-bold text-slate-900">
              <Ban className="h-4 w-4 text-rose-600" />
              Há»§y váº­n Ä‘Æ¡n {cancelTarget}
            </h3>
            <p className="text-xs text-slate-500">
              Chá»‰ há»§y Ä‘Æ°á»£c khi tÃ i xáº¿ chÆ°a láº¥y hÃ ng. Náº¿u Ä‘Æ¡n Ä‘Ã£ Ä‘Æ°á»£c gÃ¡n tÃ i xáº¿, há»‡ thá»‘ng sáº½ tá»±
              thu há»“i Ä‘Æ¡n khá»i danh sÃ¡ch láº¥y hÃ ng cá»§a tÃ i xáº¿.
            </p>
            <label htmlFor="order-cancel-reason" className="block text-xs font-semibold text-slate-600">LÃ½ do há»§y</label>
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
                KhÃ´ng há»§y
              </button>
              <button
                type="submit"
                disabled={cancelling}
                className="rounded-lg bg-rose-600 px-4 py-1.5 text-xs font-bold text-white disabled:opacity-60"
              >
                {cancelling ? 'Äang há»§y...' : 'XÃ¡c nháº­n há»§y Ä‘Æ¡n'}
              </button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}

