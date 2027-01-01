import { useEffect, useMemo, useRef, useState } from 'react';
import { Camera, ExternalLink, Loader2, MapPin, Navigation, Send, Wallet } from 'lucide-react';
import { extApi, fmtTime, vnd } from '../../services/extendedApi';
import type { DispatchOrder } from '../../types/api';
import type { OptimizedRoute, ShipperCodOverview, ShipperRatingSummary, ShipperStats } from '../../types/extended';
import { RatingDetail } from '../RatingDetail';
import { LeafletMap, MapMarker } from '../LeafletMap';
import { Badge, errMsg } from '../ui';
import { Dialog } from '../Dialog';

const panelBtn = 'w-full rounded-xl bg-spx-dark py-2 text-xs font-bold text-white hover:bg-spx-deep disabled:opacity-50';

// ---------------------------------------------------------------------------
// UC31: Chia sẻ vị trí GPS THẬT của thiết bị (Geolocation watchPosition).
// Không giả lập: không lấy được vị trí thì báo lỗi rõ ràng và dừng chia sẻ.
// ---------------------------------------------------------------------------
/** Gửi ngay khi di chuyển xa hơn ngưỡng này, hoặc định kỳ dù đứng yên (để Shop/Admin thấy vị trí còn mới). */
const MOVE_THRESHOLD_M = 30;
const MIN_SEND_GAP_MS = 10_000;
const HEARTBEAT_MS = 30_000;

type Fix = { lat: number; lng: number; accuracy: number; at: number };

function distanceM(a: Fix, b: Fix) {
  const R = 6371000;
  const rad = (d: number) => (d * Math.PI) / 180;
  const dLat = rad(b.lat - a.lat);
  const dLng = rad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

function geoErrorText(err: GeolocationPositionError) {
  if (err.code === err.PERMISSION_DENIED) {
    return 'Trình duyệt đang chặn quyền vị trí (nếu từng đóng hộp hỏi quyền 3 lần, Chrome/Edge sẽ tự chặn). Bấm biểu tượng ổ khóa cạnh thanh địa chỉ → Quyền cho trang này → Vị trí: Cho phép, tải lại trang rồi bấm Chia sẻ GPS.';
  }
  if (err.code === err.POSITION_UNAVAILABLE) {
    return 'Không xác định được vị trí. Hãy bật GPS / Dịch vụ định vị trên thiết bị rồi thử lại.';
  }
  return 'Lấy vị trí quá lâu. Hãy ra nơi thoáng hoặc bật GPS độ chính xác cao rồi thử lại.';
}

export function GpsSharer({ enabled, onMessage }: { enabled: boolean; onMessage: (ok: boolean, msg: string) => void }) {
  const [sharing, setSharing] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [fix, setFix] = useState<Fix | null>(null);
  const [sentAt, setSentAt] = useState<Date | null>(null);
  const watchId = useRef<number | null>(null);
  const heartbeat = useRef<number | null>(null);
  const latest = useRef<Fix | null>(null);
  const lastSent = useRef<Fix | null>(null);
  const sendingRef = useRef(false);

  const stop = () => {
    if (watchId.current !== null) navigator.geolocation?.clearWatch(watchId.current);
    if (heartbeat.current !== null) window.clearInterval(heartbeat.current);
    watchId.current = null;
    heartbeat.current = null;
    lastSent.current = null;
    setSharing(false);
    setWaiting(false);
  };

  const send = async (f: Fix) => {
    if (sendingRef.current) return;
    sendingRef.current = true;
    try {
      await extApi.sendLocation(f.lat, f.lng, f.accuracy);
      lastSent.current = { ...f, at: Date.now() };
      setSentAt(new Date());
    } catch (err) {
      onMessage(false, errMsg(err, 'Không gửi được vị trí lên máy chủ'));
      stop();
    } finally {
      sendingRef.current = false;
    }
  };

  const onPosition = (pos: GeolocationPosition) => {
    const f: Fix = { lat: pos.coords.latitude, lng: pos.coords.longitude, accuracy: pos.coords.accuracy, at: Date.now() };
    latest.current = f;
    setFix(f);
    setWaiting(false);
    const prev = lastSent.current;
    if (!prev || (Date.now() - prev.at >= MIN_SEND_GAP_MS && distanceM(prev, f) >= MOVE_THRESHOLD_M)) send(f);
  };

  const onError = (err: GeolocationPositionError) => {
    onMessage(false, geoErrorText(err));
    // Hết thời gian chờ thì vẫn tiếp tục theo dõi; bị chặn quyền / không có định vị thì dừng hẳn.
    if (err.code !== err.TIMEOUT) stop();
  };

  const start = () => {
    if (!window.isSecureContext) {
      onMessage(false, 'Trình duyệt chỉ cho lấy GPS trên trang HTTPS hoặc localhost. Hãy mở cổng tài xế qua HTTPS (hoặc dùng app Android) để chia sẻ vị trí thật.');
      return;
    }
    if (!('geolocation' in navigator)) {
      onMessage(false, 'Trình duyệt này không hỗ trợ định vị GPS.');
      return;
    }
    if (!window.confirm('Cho phép FDeli chia sẻ vị trí với hệ thống điều phối trong khi mở trang tài xế? Bạn có thể dừng bất cứ lúc nào.')) return;
    setSharing(true);
    setWaiting(true);
    watchId.current = navigator.geolocation.watchPosition(onPosition, onError, {
      enableHighAccuracy: true,
      maximumAge: 5_000,
      timeout: 20_000,
    });
    // Đứng yên thì watchPosition có thể không báo vị trí mới: định kỳ gửi lại vị trí thật gần nhất.
    heartbeat.current = window.setInterval(() => {
      const f = latest.current;
      if (f && (!lastSent.current || Date.now() - lastSent.current.at >= HEARTBEAT_MS)) send(f);
    }, 5_000);
  };

  useEffect(() => () => stop(), []);
  useEffect(() => {
    if (!enabled && sharing) stop();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled]);

  const lowAccuracy = fix && fix.accuracy > 500;
  return (
    <div className="mt-2 flex items-center justify-between gap-2 rounded-xl bg-white/10 px-3 py-2 text-[11px]">
      <div className="flex min-w-0 items-center gap-1.5">
        <MapPin className={`h-3.5 w-3.5 shrink-0 ${sharing ? 'text-emerald-400' : 'text-slate-400'}`} />
        {sharing && waiting && !fix ? (
          <span className="flex items-center gap-1"><Loader2 className="h-3 w-3 animate-spin" /> Đang lấy vị trí GPS…</span>
        ) : fix ? (
          <span className="truncate" title={lowAccuracy ? 'Thiết bị không có GPS, vị trí ước lượng qua mạng nên sai số lớn' : undefined}>
            {fix.lat.toFixed(5)}, {fix.lng.toFixed(5)} · ±{Math.round(fix.accuracy)}m
            {sentAt && ` · gửi ${sentAt.toLocaleTimeString('vi-VN')}`}
            {lowAccuracy && <span className="text-amber-300"> (sai số lớn)</span>}
          </span>
        ) : (
          <span>{enabled ? 'Chưa chia sẻ vị trí' : 'Bật ONLINE để chia sẻ vị trí'}</span>
        )}
      </div>
      <button
        type="button"
        disabled={!enabled}
        onClick={sharing ? stop : start}
        className={`shrink-0 rounded-full px-2.5 py-0.5 font-bold ${sharing ? 'bg-emerald-700 text-white' : 'bg-white/20 text-white'} disabled:opacity-40`}
      >
        {sharing ? 'Dừng chia sẻ' : 'Chia sẻ GPS'}
      </button>
    </div>
  );
}

// ---------------------------------------------------------------------------
// UC19: Lộ trình tối ưu + bản đồ + chỉ đường
// ---------------------------------------------------------------------------
export function ShipperRoutePanel({ shipperCode }: { shipperCode?: string }) {
  const [type, setType] = useState<'delivery' | 'pickup'>('delivery');
  const [route, setRoute] = useState<OptimizedRoute | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      setRoute(await extApi.shipperRoute(type, shipperCode));
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [type]);

  const markers = useMemo<MapMarker[]>(() => {
    if (!route) return [];
    return [
      { lat: route.origin.lat, lng: route.origin.lng, label: route.origin.label, text: route.origin.source === 'GPS' ? '★' : 'H', color: '#0f172a' },
      ...route.stops.map((s) => ({
        lat: s.lat,
        lng: s.lng,
        label: `${s.sequence}. ${s.trackingCode}`,
        text: String(s.sequence),
        popup: `${s.sequence}. ${s.trackingCode}\n${s.contactName} · ${s.contactPhone}\n${s.address}, ${s.district}`,
      })),
    ];
  }, [route]);
  const path = useMemo(() => (route ? route.path ?? [route.origin, ...route.stops] : []), [route]);

  return (
    <div className="space-y-3 text-xs">
      <div className="grid grid-cols-2 gap-1 rounded-xl bg-slate-200 p-1 font-bold">
        {(['delivery', 'pickup'] as const).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setType(t)}
            className={`rounded-lg py-1.5 ${type === t ? 'bg-white text-spx-dark shadow' : 'text-slate-600'}`}
          >
            {t === 'delivery' ? 'Tuyến giao hàng' : 'Tuyến lấy hàng'}
          </button>
        ))}
      </div>
      {error && <div className="rounded-xl border border-rose-200 bg-rose-50 p-3 font-semibold text-rose-700">{error}</div>}
      {loading && <div className="py-6 text-center text-slate-500"><Loader2 className="mx-auto h-5 w-5 animate-spin" /></div>}
      {route && !loading && (
        <>
          <LeafletMap markers={markers} path={path} dashedPath={!route.path} height={260} />
          <div className="grid grid-cols-3 gap-2 text-center">
            <div className="rounded-xl bg-white p-2 shadow-sm">
              <div className="text-[10px] text-slate-500">{route.distanceSource === 'ROAD' ? 'Quãng đường bộ' : 'Đường chim bay'}</div>
              <div className="font-black text-slate-900">{route.totalDistanceKm} km</div>
            </div>
            <div className="rounded-xl bg-white p-2 shadow-sm">
              <div className="text-[10px] text-slate-500">Dự kiến</div>
              <div className="font-black text-slate-900">{route.estimatedDurationMinutes} phút</div>
            </div>
            <div className="rounded-xl bg-white p-2 shadow-sm">
              <div className="text-[10px] text-slate-500">Tiết kiệm</div>
              <div className="font-black text-emerald-700">{route.savedPercent}%</div>
            </div>
          </div>
          <div className="text-[10px] text-slate-500">
            Xuất phát: {route.origin.label} ({route.origin.source === 'GPS' ? 'GPS' : 'bưu cục'}) · {route.algorithm} · Chưa tối ưu: {route.naiveDistanceKm} km
            {route.stops.length > 0 && (
              <> · Tọa độ chính xác: {route.stops.filter((s) => s.locationAccuracy === 'EXACT').length}/{route.stops.length} điểm</>
            )}
          </div>
          {route.stops.length === 0 ? (
            <div className="py-8 text-center text-slate-500">Không có điểm dừng nào cho tuyến này.</div>
          ) : (
            <>
              <a href={route.googleMapsUrl} target="_blank" rel="noreferrer" className={`${panelBtn} flex items-center justify-center gap-1.5`}>
                <Navigation className="h-3.5 w-3.5" /> Mở toàn tuyến trên Google Maps
              </a>
              {route.stops.map((s) => (
                <div key={s.trackingCode} className="flex gap-3 rounded-2xl border border-slate-200 bg-white p-3 shadow-sm">
                  <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-spx-dark font-black text-white">{s.sequence}</div>
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center justify-between">
                      <span className="font-mono font-black">{s.trackingCode}</span>
                      <span className="text-[10px] text-slate-500">+{s.legDistanceKm} km · ~{s.etaMinutes}′</span>
                    </div>
                    <div className="text-slate-700">{s.contactName} · {s.contactPhone}</div>
                    <div className="truncate text-slate-500">{s.address}, {s.district}</div>
                    {s.locationAccuracy === 'APPROXIMATE' && (
                      <div
                        className="mt-0.5 text-[10px] font-semibold text-amber-700"
                        title="Chưa xác định được tọa độ chính xác; nút Chỉ đường vẫn tìm theo địa chỉ"
                      >
                        Vị trí trên bản đồ là gần đúng
                      </div>
                    )}
                    <div className="mt-1 flex items-center justify-between">
                      {s.codAmount > 0 ? <span className="font-bold text-spx-dark">COD {vnd(s.codAmount)}</span> : <span />}
                      <a href={s.navigationUrl} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 font-bold text-sky-700">
                        Chỉ đường <ExternalLink className="h-3 w-3" />
                      </a>
                    </div>
                  </div>
                </div>
              ))}
            </>
          )}
        </>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// UC22: Nộp tiền COD cuối ca
// ---------------------------------------------------------------------------
const REMIT_TONE: Record<string, string> = { SUBMITTED: 'amber', CONFIRMED: 'green', REJECTED: 'red' };
const REMIT_LABEL: Record<string, string> = { SUBMITTED: 'Chờ xác nhận', CONFIRMED: 'Đã xác nhận', REJECTED: 'Bị từ chối' };

export function ShipperCodPanel({ shipperCode, onChanged }: { shipperCode?: string; onChanged?: () => void }) {
  const [data, setData] = useState<ShipperCodOverview | null>(null);
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const load = async () => {
    try {
      setData(await extApi.shipperCod(shipperCode));
    } catch (err) {
      setError(errMsg(err));
    }
  };
  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const remit = async () => {
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const r = await extApi.remitCod(note || undefined);
      setSuccess(`Đã tạo phiếu nộp ${r.remittanceCode}: ${vnd(r.amount)} cho ${r.orderCount} đơn. Chờ bưu cục xác nhận.`);
      setNote('');
      await load();
      onChanged?.();
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  if (!data) return <div className="py-8 text-center text-xs text-slate-500">{error || 'Đang tải…'}</div>;
  return (
    <div className="space-y-3 text-xs">
      {error && <div className="rounded-xl border border-rose-200 bg-rose-50 p-3 font-semibold text-rose-700">{error}</div>}
      {success && <div className="rounded-xl border border-emerald-200 bg-emerald-50 p-3 font-semibold text-emerald-700">{success}</div>}
      <div className="grid grid-cols-2 gap-2">
        <div className="rounded-xl bg-white p-3 shadow-sm">
          <div className="text-[10px] text-slate-500">Đang giữ (chưa nộp)</div>
          <div className="text-lg font-black text-spx-dark">{vnd(data.pendingAmount)}</div>
          <div className="text-[10px] text-slate-500">{data.pendingOrders.length} đơn</div>
        </div>
        <div className="rounded-xl bg-white p-3 shadow-sm">
          <div className="text-[10px] text-slate-500">Tổng COD đang giữ</div>
          <div className="text-lg font-black text-slate-900">{vnd(data.codHolding)}</div>
          <div className="text-[10px] text-slate-500">gồm phiếu chờ duyệt</div>
        </div>
      </div>
      {data.activeRemittance && (
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-3 text-amber-800">
          Phiếu <b>{data.activeRemittance.remittanceCode}</b> ({vnd(data.activeRemittance.amount)}) đang chờ bưu cục xác nhận.
        </div>
      )}
        <div className="space-y-2 rounded-2xl border border-slate-200 bg-white p-3">
          <div className="font-bold text-slate-800">Đơn chờ nộp tiền</div>
          {data.pendingOrders.length === 0 ? (
            <div className="text-slate-500">Không có khoản COD nào cần nộp.</div>
          ) : (
            data.pendingOrders.map((o) => (
              <div key={o.trackingCode} className="flex justify-between border-b border-slate-50 pb-1">
                <span className="font-mono">{o.trackingCode}</span>
                <span className="font-bold">{vnd(o.codAmount)}</span>
              </div>
            ))
          )}
          <input
            value={note}
            onChange={(e) => setNote(e.target.value)}
            aria-label="Ghi chú nộp tiền COD"
            placeholder="Ghi chú (vd: nộp tại quầy HUB-Q1)"
            className="w-full rounded-lg border border-slate-200 px-2.5 py-1.5"
          />
          <button type="button" disabled={!!data.activeRemittance || busy || data.pendingOrders.length === 0 || !!shipperCode} onClick={remit} className={`${panelBtn} flex items-center justify-center gap-1.5`}>
            <Wallet className="h-3.5 w-3.5" /> Nộp {vnd(data.pendingAmount)} về bưu cục
          </button>
        </div>
      <div className="font-bold text-slate-800">Lịch sử phiếu đã lập</div>
      <p className="text-slate-600">Đơn vừa giao nằm ở mục Đơn chờ nộp tiền cho đến khi lập phiếu mới.</p>
      {data.history.length === 0 && <div className="text-slate-500">Chưa có phiếu nộp nào.</div>}
      {data.history.map((r) => (
        <div key={r.remittanceCode} className="rounded-xl border border-slate-200 bg-white p-2.5">
          <div className="flex items-center justify-between">
            <span className="font-mono font-bold">{r.remittanceCode}</span>
            <Badge tone={REMIT_TONE[r.status]}>{REMIT_LABEL[r.status]}</Badge>
          </div>
          <div className="mt-1 flex justify-between text-slate-600">
            <span>{r.orderCount} đơn · {fmtTime(r.submittedAt)}</span>
            <b>{vnd(r.amount)}</b>
          </div>
          {r.reviewNote && <div className="mt-1 text-[11px] text-slate-500">Ghi chú duyệt: {r.reviewNote}</div>}
        </div>
      ))}
    </div>
  );
}

// ---------------------------------------------------------------------------
// UC23: Thống kê thu nhập & hiệu suất
// ---------------------------------------------------------------------------
export function ShipperStatsPanel({ shipperCode }: { shipperCode?: string }) {
  const [days, setDays] = useState(7);
  const [stats, setStats] = useState<ShipperStats | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    extApi.shipperStats(days, shipperCode).then(setStats).catch((err) => setError(errMsg(err)));
  }, [days, shipperCode]);

  if (!stats) return <div className="py-8 text-center text-xs text-slate-500">{error || 'Đang tải…'}</div>;
  const max = Math.max(1, ...stats.daily.map((d) => d.earnings));
  return (
    <div className="space-y-3 text-xs">
      <div className="flex gap-1">
        {[7, 14, 30].map((d) => (
          <button key={d} type="button" onClick={() => setDays(d)} className={`flex-1 rounded-lg py-1.5 font-bold ${days === d ? 'bg-spx-dark text-white' : 'bg-white text-slate-600'}`}>
            {d} ngày
          </button>
        ))}
      </div>
      <div className="rounded-2xl bg-slate-900 p-3 text-white">
        <div className="text-[10px] text-slate-400">Hôm nay ({stats.today.date})</div>
        <div className="text-2xl font-black text-orange-300">{vnd(stats.today.earnings)}</div>
        <div className="mt-1 grid grid-cols-4 gap-1 text-center text-[10px]">
          <div><b className="block text-sm">{stats.today.pickups}</b>lấy</div>
          <div><b className="block text-sm">{stats.today.delivered}</b>giao</div>
          <div><b className="block text-sm">{stats.today.failed}</b>thất bại</div>
          <div><b className="block text-sm">{stats.today.successRate}%</b>thành công</div>
        </div>
      </div>
      <div className="grid grid-cols-2 gap-2">
        <div className="rounded-xl bg-white p-3 shadow-sm">
          <div className="text-[10px] text-slate-500">Thu nhập {days} ngày</div>
          <div className="text-base font-black">{vnd(stats.totals.earnings)}</div>
          <div className="text-[10px] text-slate-500">TB {vnd(stats.totals.averageEarningPerDay)}/ngày</div>
        </div>
        <div className="rounded-xl bg-white p-3 shadow-sm">
          <div className="text-[10px] text-slate-500">Tỷ lệ giao thành công</div>
          <div className="text-base font-black text-emerald-700">{stats.totals.successRate}%</div>
          <div className="text-[10px] text-slate-500">{stats.totals.delivered} giao · {stats.totals.failed} thất bại</div>
        </div>
      </div>
      <div className="rounded-2xl border border-slate-200 bg-white p-3">
        <div className="mb-2 font-bold text-slate-800">Thu nhập theo ngày</div>
        <div className="flex h-28 items-end gap-0.5">
          {stats.daily.map((d) => (
            <div key={d.date} className="group relative flex-1">
              <div className="rounded-t bg-spx-orange/80 group-hover:bg-spx-orange" style={{ height: `${Math.max(2, (d.earnings / max) * 100)}px` }} title={`${d.date}: ${vnd(d.earnings)} · ${d.delivered} giao`} />
            </div>
          ))}
        </div>
        <div className="mt-1 flex justify-between text-[9px] text-slate-500">
          <span>{stats.from}</span>
          <span>{stats.to}</span>
        </div>
      </div>
      <div className="rounded-xl bg-slate-100 p-2.5 text-[10px] text-slate-600">
        Cách tính: lấy hàng {vnd(Number(stats.earningRules.PICKUP_FLAT))}/đơn · giao thành công {vnd(Number(stats.earningRules.DELIVERY_FLAT))} + {Number(stats.earningRules.DELIVERY_FEE_PERCENT)}% cước · giao thất bại {vnd(Number(stats.earningRules.FAILED_FLAT))}/lần
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------
// UC33: Chụp ảnh minh chứng trước khi xác nhận giao
// ---------------------------------------------------------------------------
export function DeliverWithProofModal({ order, onClose, onDone }: { order: DispatchOrder; onClose: () => void; onDone: (msg: string) => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<string | null>(null);
  const [codCollected, setCodCollected] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!file) return;
    const url = URL.createObjectURL(file);
    setPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [file]);

  const submit = async () => {
    if (!file) {
      setError('Vui lòng chụp/chọn ảnh minh chứng giao hàng');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const uploaded = await extApi.uploadProof(order.trackingCode, file);
      await extApi.deliverWithProof(order.trackingCode, {
        proofImageUrl: uploaded.proofImageUrl,
        codCollected: order.codAmount > 0 ? codCollected : undefined,
        receiverSignature: order.receiverName,
      });
      onDone(`Giao thành công ${order.trackingCode} kèm ảnh minh chứng (${Math.round(uploaded.sizeBytes / 1024)} KB).`);
    } catch (err) {
      setError(errMsg(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Dialog label={`Xác nhận giao ${order.trackingCode}`} onClose={onClose} className="bg-slate-900/60">
      <div className="w-full max-w-sm space-y-3 rounded-2xl bg-white p-5 text-xs shadow-xl">
        <h3 className="text-sm font-bold text-slate-900">Xác nhận giao — {order.trackingCode}</h3>
        <div className="text-slate-600">Người nhận: <b>{order.receiverName}</b> · {order.receiverAddress}</div>
        <label className="flex cursor-pointer flex-col items-center justify-center gap-1 rounded-xl border-2 border-dashed border-slate-300 p-4 text-slate-500 focus-within:border-spx-orange hover:border-spx-orange">
          {preview ? <img src={preview} alt="Ảnh minh chứng" className="max-h-48 rounded-lg" /> : <Camera className="h-8 w-8" />}
          <span>{file ? `${file.name} · ${Math.round(file.size / 1024)} KB` : 'Chụp ảnh / chọn ảnh (JPG, PNG, WEBP ≤ 5MB)'}</span>
          <input type="file" accept="image/jpeg,image/png,image/webp" capture="environment" className="sr-only" onChange={(e) => setFile(e.target.files?.[0] || null)} />
        </label>
        {order.codAmount > 0 && (
          <label className="flex items-center gap-2">
            <input type="checkbox" checked={codCollected} onChange={(e) => setCodCollected(e.target.checked)} />
            Đã thu đủ COD <b className="text-spx-dark">{vnd(order.codAmount)}</b>
          </label>
        )}
        {error && <div className="rounded-xl border border-rose-200 bg-rose-50 p-2.5 font-semibold text-rose-700">{error}</div>}
        <div className="flex justify-end gap-2">
          <button type="button" onClick={onClose} className="rounded-lg border border-slate-200 px-3 py-1.5 font-semibold">Hủy</button>
          <button type="button" disabled={busy} onClick={submit} className="inline-flex items-center gap-1 rounded-lg bg-emerald-700 px-4 py-1.5 font-bold text-white disabled:opacity-50">
            {busy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />} Tải ảnh &amp; xác nhận
          </button>
        </div>
      </div>
    </Dialog>
  );
}

/** Ảnh minh chứng yêu cầu JWT nên tải dạng blob rồi hiển thị. */
export function ProofImage({ url }: { url: string }) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let revoked: string | null = null;
    if (!url.startsWith('/api/')) {
      setSrc(url);
      return;
    }
    extApi
      .proofObjectUrl(url)
      .then((u) => {
        revoked = u;
        setSrc(u);
      })
      .catch(() => setFailed(true));
    return () => {
      if (revoked) URL.revokeObjectURL(revoked);
    };
  }, [url]);
  if (failed) return <span className="text-[11px] text-slate-500">Không tải được ảnh minh chứng</span>;
  if (!src) return <span className="text-[11px] text-slate-500">Đang tải ảnh…</span>;
  return <img src={src} alt="Ảnh minh chứng giao hàng" className="max-h-40 rounded-lg border border-slate-200" />;
}

/** UC14: Tài xế xem đánh giá của chính mình — ẩn danh Shop. Admin xem thử thì dùng API chi tiết. */
export function ShipperRatingsPanel({ shipperCode }: { shipperCode?: string }) {
  const [summary, setSummary] = useState<ShipperRatingSummary | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    (shipperCode ? extApi.shipperRatingDetail(shipperCode) : extApi.myRatings())
      .then(setSummary)
      .catch((err) => setError(errMsg(err)));
  }, [shipperCode]);

  if (!summary) return <div className="py-8 text-center text-xs text-slate-500">{error || 'Đang tải…'}</div>;
  return (
    <div className="space-y-2">
      <p className="text-[11px] text-slate-500">Đánh giá từ Shop sau mỗi đơn giao thành công. Thông tin Shop được ẩn danh.</p>
      <RatingDetail summary={summary} />
    </div>
  );
}
