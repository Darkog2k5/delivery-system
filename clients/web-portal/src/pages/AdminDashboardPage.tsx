import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  LayoutDashboard,
  UserCheck,
  Search,
  RefreshCw,
  Building2,
  AlertTriangle,
  ExternalLink,
  BrainCircuit,
  CalendarClock,
} from 'lucide-react';
import { ApiError, getStoredUser, fdeliApi } from '../services/api';
import {
  DispatchDashboardData,
  DispatchOrder,
  EtaMetricsData,
  ShipperProfile,
} from '../types/api';
import { AutoAssignPanel } from '../components/admin/AutoAssignPanel';
import { EtaLearningPanel } from '../components/admin/EtaLearningPanel';
import { Pagination, usePaged } from '../components/ui';
import {
  ORDER_STATUS_META,
  formatCurrency,
  formatDateTime,
  formatEtaRange,
} from '../utils/status';

export function AdminDashboardPage() {
  const navigate = useNavigate();
  const user = getStoredUser();

  const [dashboard, setDashboard] = useState<DispatchDashboardData | null>(null);
  const [etaMetrics, setEtaMetrics] = useState<EtaMetricsData | null>(null);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [hubFilter, setHubFilter] = useState('ALL');
  const [searchTerm, setSearchTerm] = useState('');
  const [selectedShipper, setSelectedShipper] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [toastMsg, setToastMsg] = useState<string | null>(null);
  const ordersPaged = usePaged(dashboard?.orders, 10, `${statusFilter}|${hubFilter}`);

  const loadDashboard = async () => {
    setLoading(true);
    setErrorMsg(null);
    try {
      const [data, metrics] = await Promise.all([
        fdeliApi.getDispatchDashboard({
          status: statusFilter,
          hubCode: hubFilter,
          search: searchTerm,
        }),
        fdeliApi.getEtaMetrics().catch(() => null),
      ]);
      setDashboard(data);
      if (metrics) setEtaMetrics(metrics);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401) navigate('/login');
        else setErrorMsg(err.message);
      } else {
        setErrorMsg('Không thể tải dữ liệu Master Dashboard');
      }
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!user) {
      navigate('/login');
      return;
    }
    loadDashboard();
  }, [statusFilter, hubFilter]);

  /** Tài xế mặc định cho đơn: cùng bưu cục, ưu tiên ONLINE rồi ít đơn đang giữ nhất. */
  const defaultShipperFor = (order: DispatchOrder): string => {
    const shippers = dashboard?.shippers ?? [];
    const best = (list: ShipperProfile[]) =>
      [...list].sort(
        (a, b) =>
          Number(b.isOnline) - Number(a.isOnline) ||
          a.activeOrdersCount - b.activeOrdersCount ||
          a.shipperCode.localeCompare(b.shipperCode),
      )[0];
    return (best(shippers.filter((s) => s.hubCode === order.hubCode)) || best(shippers))?.shipperCode || '';
  };

  const shipperLabel = (s: ShipperProfile) =>
    `${s.shipperCode} · ${s.isOnline ? 'ONLINE' : 'offline'} · ${s.activeOrdersCount} đơn`;

  const handleAssign = async (order: DispatchOrder) => {
    const trackingCode = order.trackingCode;
    const shipperCode = selectedShipper[trackingCode] || defaultShipperFor(order);
    if (!shipperCode) {
      setErrorMsg('Chưa có tài xế nào trong hệ thống để gán');
      return;
    }
    setErrorMsg(null);
    setToastMsg(null);
    try {
      await fdeliApi.assignShipper(trackingCode, shipperCode);
      setToastMsg(
        `Đã gán vận đơn ${trackingCode} cho ${shipperCode} và đồng bộ sự kiện sang Tracking Service!`,
      );
      await loadDashboard();
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : 'Gán tài xế thất bại');
    }
  };

  return (
    <div className="mx-auto max-w-7xl px-4 py-7 sm:px-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="flex items-center gap-2 text-2xl font-bold text-slate-900">
            <LayoutDashboard className="h-6 w-6 text-spx-dark" />
            FDeli Master Dashboard Điều Phối Toàn Hệ Thống
          </h1>
          <p className="text-sm text-slate-500">
            Giám sát mạng lưới Hub toàn quốc · Điều phối tài xế · Đánh giá mô hình AI dự báo ETA
          </p>
        </div>
        <button
          onClick={loadDashboard}
          className="inline-flex items-center gap-2 rounded-xl border border-slate-200 bg-white px-4 py-2 text-xs font-bold text-slate-700 shadow-sm hover:bg-slate-50"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          Đồng bộ dữ liệu
        </button>
      </div>

      {errorMsg && (
        <div className="mt-4 flex items-center gap-2 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-semibold text-rose-800">
          <AlertTriangle className="h-4 w-4 shrink-0" />
          {errorMsg}
        </div>
      )}
      {toastMsg && (
        <div className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-semibold text-emerald-800">
          {toastMsg}
        </div>
      )}

      {dashboard && (
        <>
          {/* KPI Grid */}
          <div className="mt-6 grid grid-cols-2 lg:grid-cols-5 gap-4">
            <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-sm">
              <div className="text-xs font-semibold text-slate-500">Tổng vận đơn</div>
              <div className="mt-1 text-2xl font-black text-slate-900">
                {dashboard.summary.totalOrders}
              </div>
            </div>
            <div className="rounded-2xl border border-amber-200 bg-amber-50/50 p-4 shadow-sm">
              <div className="text-xs font-semibold text-amber-700">Chờ điều phối (CREATED)</div>
              <div className="mt-1 text-2xl font-black text-amber-700">
                {dashboard.summary.byStatus.CREATED || 0}
              </div>
            </div>
            <div className="rounded-2xl border border-orange-200 bg-orange-50/50 p-4 shadow-sm">
              <div className="text-xs font-semibold text-spx-dark">Đang đi giao</div>
              <div className="mt-1 text-2xl font-black text-spx-dark">
                {dashboard.summary.byStatus.OUT_FOR_DELIVERY || 0}
              </div>
            </div>
            <div className="rounded-2xl border border-emerald-200 bg-emerald-50/50 p-4 shadow-sm">
              <div className="text-xs font-semibold text-emerald-700">Giao thành công</div>
              <div className="mt-1 text-2xl font-black text-emerald-700">
                {dashboard.summary.byStatus.DELIVERED || 0}
              </div>
            </div>
            <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-sm col-span-2 lg:col-span-1">
              <div className="text-xs font-semibold text-slate-500">Tổng giá trị COD</div>
              <div className="mt-1 text-xl font-black text-slate-900">
                {formatCurrency(dashboard.summary.totalCodAmount)}
              </div>
            </div>
          </div>

          {/* AI ETA Model Evaluation & Feature Importance Panel */}
          {etaMetrics && (
            <div className="mt-6 rounded-2xl border border-emerald-200 bg-white p-5 shadow-sm">
              <div className="flex flex-col md:flex-row md:items-center justify-between gap-3 border-b border-slate-100 pb-4">
                <div>
                  <h2 className="flex items-center gap-2 text-base font-bold text-slate-900">
                    <BrainCircuit className="h-5 w-5 text-emerald-600" />
                    Mô Hình AI Dự Báo Thời Gian Giao Hàng ({etaMetrics.algorithm})
                  </h2>
                  <p className="mt-0.5 text-xs text-slate-500">
                    Phạm vi: {etaMetrics.datasetSummary.scope} · Dữ liệu:{' '}
                    <b>{etaMetrics.datasetSummary.totalSamples.toLocaleString('vi-VN')} đơn mô phỏng</b> (
                    {etaMetrics.datasetSummary.locationsCount} điểm khai thác), chấm trên{' '}
                    {etaMetrics.datasetSummary.testSamples.toLocaleString('vi-VN')} đơn không dùng để học
                  </p>
                  {etaMetrics.learning && (
                    <p className="mt-0.5 text-xs font-semibold text-amber-800">
                      Đang dùng bản học thêm số {etaMetrics.learning.version}. Chỉ số ở khung này vẫn chấm trên đơn mô phỏng gốc nên có thể
                      kém hơn bản gốc; kết quả trên đơn đã giao xem ở khung bên dưới.
                    </p>
                  )}
                  {etaMetrics.baseline && !etaMetrics.learning && (
                    <p className="mt-0.5 text-xs text-slate-500">
                      Đối chứng – {etaMetrics.baseline.name}: MAE {etaMetrics.baseline.maeHours} giờ
                    </p>
                  )}
                </div>
                <div className="flex flex-wrap gap-2 text-xs">
                  <span className="rounded-lg bg-emerald-50 border border-emerald-200 px-3 py-1.5 font-bold text-emerald-800">
                    MAE: {etaMetrics.metrics.maeHours} giờ
                  </span>
                  <span className="rounded-lg bg-sky-50 border border-sky-200 px-3 py-1.5 font-bold text-sky-800">
                    RMSE: {etaMetrics.metrics.rmseHours} giờ
                  </span>
                  <span className="rounded-lg bg-indigo-50 border border-indigo-200 px-3 py-1.5 font-bold text-indigo-800">
                    R²: {etaMetrics.metrics.r2Score}
                  </span>
                  <span className="rounded-lg bg-amber-50 border border-amber-200 px-3 py-1.5 font-bold text-amber-800">
                    Giao đúng khoảng ngày khách thấy: {(etaMetrics.metrics.dayWindowCoverageRate * 100).toFixed(1)}%
                  </span>
                </div>
              </div>

              <div className="mt-4 grid grid-cols-1 lg:grid-cols-12 gap-5 text-xs">
                <div className="lg:col-span-7 space-y-2">
                  <div className="font-bold text-slate-700">
                    Mức độ ảnh hưởng của đặc trưng (Feature Importance)
                  </div>
                  {etaMetrics.featureImportance.slice(0, 6).map((fi) => (
                    <div key={fi.feature} className="space-y-1">
                      <div className="flex items-center justify-between text-[11px]">
                        <span className="font-medium text-slate-700">{fi.label}</span>
                        <span className="font-mono font-bold text-slate-900">
                          {fi.percentage}%
                        </span>
                      </div>
                      <div className="h-2 w-full rounded-full bg-slate-100 overflow-hidden">
                        <div
                          className="h-full rounded-full bg-emerald-500"
                          style={{ width: `${Math.min(100, Math.max(3, fi.percentage))}%` }}
                        />
                      </div>
                    </div>
                  ))}
                </div>

                <div className="lg:col-span-5 rounded-xl bg-slate-50 p-4 space-y-2.5">
                  <div className="font-bold text-slate-800">
                    Cơ sở lý thuyết &amp; Hàm mất mát Pinball Loss
                  </div>
                  <div className="grid grid-cols-3 gap-2 text-center">
                    <div className="rounded-lg bg-white border border-slate-200 p-2">
                      <div className="text-[10px] text-slate-500">Pinball q=0.10</div>
                      <div className="font-mono font-bold text-slate-800">
                        {etaMetrics.metrics.pinballLoss10}
                      </div>
                    </div>
                    <div className="rounded-lg bg-white border border-slate-200 p-2">
                      <div className="text-[10px] text-slate-500">Pinball q=0.50</div>
                      <div className="font-mono font-bold text-slate-800">
                        {etaMetrics.metrics.pinballLoss50}
                      </div>
                    </div>
                    <div className="rounded-lg bg-white border border-slate-200 p-2">
                      <div className="text-[10px] text-slate-500">Pinball q=0.90</div>
                      <div className="font-mono font-bold text-slate-800">
                        {etaMetrics.metrics.pinballLoss90}
                      </div>
                    </div>
                  </div>
                  <ul className="list-disc pl-4 space-y-1 text-[11px] text-slate-600">
                    {etaMetrics.theoreticalFoundations.map((ref, idx) => (
                      <li key={idx}>{ref}</li>
                    ))}
                  </ul>
                </div>
              </div>
            </div>
          )}

          <EtaLearningPanel
            onModelChanged={() => {
              fdeliApi.getEtaMetrics().then(setEtaMetrics).catch(() => {});
            }}
          />

          {/* Hubs & Shippers Status */}
          <div className="mt-6 grid grid-cols-1 lg:grid-cols-2 gap-5">
            <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
              <h2 className="flex items-center gap-2 text-sm font-bold text-slate-900">
                <Building2 className="h-4 w-4 text-spx-dark" />
                Mạng lưới Bưu cục / Hub Khai thác Toàn quốc ({dashboard.hubs.length})
              </h2>
              <div tabIndex={0} role="region" aria-label="Danh sách bưu cục" className="mt-3 grid grid-cols-1 sm:grid-cols-2 gap-2.5 text-xs max-h-56 overflow-y-auto">
                {dashboard.hubs.map((h) => (
                  <div key={h.hubCode} className="rounded-xl border border-slate-100 bg-slate-50 p-3">
                    <div className="font-bold text-slate-900">
                      {h.hubCode} · {h.district}
                    </div>
                    <div className="text-slate-600">{h.hubName}</div>
                  </div>
                ))}
              </div>
            </div>

            <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
              <h2 className="flex items-center gap-2 text-sm font-bold text-slate-900">
                <UserCheck className="h-4 w-4 text-spx-dark" />
                Đội ngũ Tài xế Shipper ({dashboard.summary.onlineShippers}/
                {dashboard.summary.totalShippers} Online)
              </h2>
              <div tabIndex={0} role="region" aria-label="Danh sách tài xế" className="mt-3 max-h-72 space-y-2 overflow-y-auto pr-1 text-xs">
                {dashboard.shippers.map((s) => (
                  <div
                    key={s.shipperCode}
                    className="flex items-center justify-between rounded-xl border border-slate-100 bg-slate-50 px-3.5 py-2.5"
                  >
                    <div>
                      <span className="font-mono font-bold text-slate-900">{s.shipperCode}</span>{' '}
                      · <span className="font-semibold">{s.fullName}</span>{' '}
                      <span className="text-slate-500">({s.hubCode})</span>
                    </div>
                    <div className="flex items-center gap-3">
                      <span className="text-slate-600">Đơn đang giữ: {s.activeOrdersCount}</span>
                      <span
                        className={`rounded-full px-2 py-0.5 text-[10px] font-bold ${
                          s.isOnline
                            ? 'bg-emerald-100 text-emerald-700'
                            : 'bg-slate-200 text-slate-600'
                        }`}
                      >
                        {s.isOnline ? 'ONLINE' : 'OFFLINE'}
                      </span>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </div>

          <AutoAssignPanel
            hubFilter={hubFilter}
            pendingCount={dashboard.summary.byStatus.CREATED || 0}
            onAssigned={loadDashboard}
          />

          {/* Filter Bar & Master Orders Table */}
          <div className="mt-6 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
              <div className="flex flex-wrap items-center gap-2">
                <select
                  aria-label="Lọc theo trạng thái"
                  value={statusFilter}
                  onChange={(e) => setStatusFilter(e.target.value)}
                  className="rounded-xl border border-slate-200 px-3 py-2 text-xs font-semibold"
                >
                  <option value="ALL">Tất cả trạng thái</option>
                  {Object.keys(ORDER_STATUS_META).map((st) => (
                    <option key={st} value={st}>
                      {ORDER_STATUS_META[st].label} ({st})
                    </option>
                  ))}
                </select>

                <select
                  aria-label="Lọc theo bưu cục"
                  value={hubFilter}
                  onChange={(e) => setHubFilter(e.target.value)}
                  className="rounded-xl border border-slate-200 px-3 py-2 text-xs font-semibold"
                >
                  <option value="ALL">Tất cả bưu cục Hub</option>
                  {dashboard.hubs.map((h) => (
                    <option key={h.hubCode} value={h.hubCode}>
                      {h.hubCode} - {h.district}
                    </option>
                  ))}
                </select>
              </div>

              <div className="flex items-center gap-2">
                <div className="relative min-w-0 flex-1 sm:flex-none">
                  <Search className="absolute left-3 top-2.5 h-3.5 w-3.5 text-slate-500" />
                  <input
                    type="text"
                    value={searchTerm}
                    onChange={(e) => setSearchTerm(e.target.value)}
                    onKeyDown={(e) => e.key === 'Enter' && loadDashboard()}
                    aria-label="Tìm vận đơn"
                    placeholder="Tìm mã FDL..., tên khách..."
                    className="rounded-xl border border-slate-200 py-2 pl-8 pr-3 text-xs w-full sm:w-64"
                  />
                </div>
                <button
                  onClick={loadDashboard}
                  className="rounded-xl bg-slate-900 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-800"
                >
                  Lọc
                </button>
              </div>
            </div>

            <div className="mt-4 overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-200 text-[11px] font-bold uppercase text-slate-500">
                    <th className="py-2.5 pr-3">Mã vận đơn</th>
                    <th className="py-2.5 pr-3">Tuyến &amp; Dự kiến giao</th>
                    <th className="py-2.5 pr-3">Cước vận chuyển</th>
                    <th className="py-2.5 pr-3">COD</th>
                    <th className="py-2.5 pr-3">Trạng thái</th>
                    <th className="py-2.5 pr-3">Tài xế phụ trách</th>
                    <th className="py-2.5 text-right">Điều phối / Hành trình</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {ordersPaged.pageItems.map((order) => {
                    const meta =
                      ORDER_STATUS_META[order.orderStatus] || ORDER_STATUS_META.CREATED;
                    const canAssign =
                      order.orderStatus === 'CREATED' ||
                      (order.orderStatus === 'FAILED' && order.deliveryAttempts < 3);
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
                            {order.hubCode} · {formatDateTime(order.updatedAt)}
                          </div>
                        </td>
                        <td className="py-3 pr-3 align-top">
                          <div className="font-semibold text-slate-800">
                            {order.senderDistrict} → {order.receiverDistrict}
                          </div>
                          <div className="text-[11px] text-slate-500">
                            {order.receiverName} ({order.receiverPhone}) · {order.itemName}
                          </div>
                          {etaRange && (
                            <div className="mt-0.5 inline-flex items-center gap-1 text-[11px] font-semibold text-emerald-700">
                              <CalendarClock className="h-3 w-3" />
                              Dự kiến: {etaRange}
                            </div>
                          )}
                          {order.failReason && (
                            <div className="mt-0.5 text-[11px] font-medium text-rose-600">
                              Lý do lỗi: {order.failReason}
                            </div>
                          )}
                        </td>
                        <td className="py-3 pr-3 align-top font-bold text-spx-dark">
                          {formatCurrency(order.shippingFee)}
                        </td>
                        <td className="py-3 pr-3 align-top font-bold text-spx-dark">{formatCurrency(order.codAmount)}
                        </td>
                        <td className="py-3 pr-3 align-top">
                          <span
                            className={`inline-block rounded-full border px-2.5 py-0.5 text-[10px] font-bold ${meta.colorClass}`}
                          >
                            {meta.label}
                          </span>
                        </td>
                        <td className="py-3 pr-3 align-top">
                          {order.assignedShipperCode ? (
                            <div>
                              <div className="font-bold text-slate-800">
                                {order.assignedShipperCode}
                              </div>
                              <div className="text-[11px] text-slate-500">
                                {order.assignedShipperName}
                              </div>
                            </div>
                          ) : (
                            <span className="text-slate-500 italic">Chưa phân công</span>
                          )}
                        </td>
                        <td className="py-3 text-right align-top">
                          <div className="inline-flex items-center gap-1.5">
                            {canAssign && (
                              <>
                                <select
                                  aria-label={`Chọn tài xế cho đơn ${order.trackingCode}`}
                                  value={
                                    selectedShipper[order.trackingCode] || defaultShipperFor(order)
                                  }
                                  onChange={(e) =>
                                    setSelectedShipper({
                                      ...selectedShipper,
                                      [order.trackingCode]: e.target.value,
                                    })
                                  }
                                  className="max-w-[230px] rounded-lg border border-slate-200 px-2 py-1 text-[11px] font-medium"
                                >
                                  <optgroup label={`Cùng bưu cục ${order.hubCode}`}>
                                    {dashboard.shippers
                                      .filter((s) => s.hubCode === order.hubCode)
                                      .map((s) => (
                                        <option key={s.shipperCode} value={s.shipperCode}>
                                          {shipperLabel(s)}
                                        </option>
                                      ))}
                                  </optgroup>
                                  <optgroup label="Bưu cục khác">
                                    {dashboard.shippers
                                      .filter((s) => s.hubCode !== order.hubCode)
                                      .map((s) => (
                                        <option key={s.shipperCode} value={s.shipperCode}>
                                          {shipperLabel(s)} ({s.hubCode})
                                        </option>
                                      ))}
                                  </optgroup>
                                </select>
                                <button
                                  onClick={() => handleAssign(order)}
                                  className="rounded-lg bg-spx-dark px-2.5 py-1 text-[11px] font-bold text-white hover:bg-spx-deep"
                                >
                                  Gán đơn
                                </button>
                              </>
                            )}
                            <Link
                              to={`/track?code=${order.trackingCode}`}
                              className="inline-flex items-center gap-1 rounded-lg bg-slate-100 px-2.5 py-1 text-[11px] font-semibold text-slate-700 hover:bg-slate-200"
                            >
                              <ExternalLink className="h-3 w-3" />
                              Xem
                            </Link>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            <Pagination {...ordersPaged} onChange={ordersPaged.setPage} />
          </div>
        </>
      )}
    </div>
  );
}
