import { useEffect, useMemo, useState } from 'react';
import { Navigation } from 'lucide-react';
import { extApi, fmtTime } from '../services/extendedApi';
import type { PublicShipperLocation } from '../types/extended';
import { LeafletMap, MapMarker } from './LeafletMap';

const REFRESH_MS = 30000;

/** UC31: Vị trí tài xế trên trang tra cứu công khai — chỉ khi đơn đang giao, tự làm mới 30 giây. */
export function ShipperLiveLocation({ trackingCode, status }: { trackingCode: string; status: string }) {
  const [loc, setLoc] = useState<PublicShipperLocation | null>(null);

  useEffect(() => {
    if (status !== 'OUT_FOR_DELIVERY') {
      setLoc(null);
      return;
    }
    let alive = true;
    const load = () =>
      extApi
        .publicShipperLocation(trackingCode)
        .then((d) => alive && setLoc(d))
        .catch(() => alive && setLoc(null));
    load();
    const id = window.setInterval(load, REFRESH_MS);
    return () => {
      alive = false;
      window.clearInterval(id);
    };
  }, [trackingCode, status]);

  const markers = useMemo<MapMarker[]>(() => {
    if (!loc) return [];
    const list: MapMarker[] = [
      { ...loc.destination, label: `Điểm giao (${loc.destination.district})`, text: '⌂', color: '#0f172a' },
    ];
    if (loc.available && loc.position) {
      list.push({ ...loc.position, label: 'Tài xế', text: '🛵', color: '#EE4D2D' });
    }
    return list;
  }, [loc]);
  const path = useMemo(() => {
    if (!loc?.available || !loc.position) return undefined;
    return loc.routePath && loc.routePath.length >= 2 ? loc.routePath : [loc.position, loc.destination];
  }, [loc]);

  if (status !== 'OUT_FOR_DELIVERY' || !loc) return null;
  return (
    <div className="mt-6 rounded-xl border border-slate-200 p-4">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2 text-sm font-bold text-slate-900">
          <Navigation className="h-4 w-4 text-spx-dark" /> Vị trí tài xế
        </div>
        {loc.available ? (
          <div className="text-xs text-slate-600">
            Tài xế cách điểm giao khoảng <b>{loc.distanceKm} km</b> · dự kiến <b>{loc.etaMinutes} phút</b> · cập nhật {fmtTime(loc.updatedAt)}
          </div>
        ) : (
          <div className="text-xs text-slate-500">{loc.reason}</div>
        )}
      </div>
      <LeafletMap markers={markers} path={path} height={260} />
    </div>
  );
}
