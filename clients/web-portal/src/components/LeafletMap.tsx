import { useEffect, useRef } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';

export interface MapMarker {
  lat: number;
  lng: number;
  label: string;
  /** Chữ hiển thị trong chấm tròn (vd số thứ tự điểm dừng). */
  text?: string;
  color?: string;
  popup?: string;
}

const escapeHtml = (s: string) =>
  s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c] as string);

/** Bản đồ OpenStreetMap (Leaflet) dùng chung cho lộ trình shipper và vị trí công khai (UC19/UC31). */
export function LeafletMap({ markers, path, dashedPath = true, height = 320 }: { markers: MapMarker[]; path?: { lat: number; lng: number }[]; dashedPath?: boolean; height?: number }) {
  const el = useRef<HTMLDivElement>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerRef = useRef<L.LayerGroup | null>(null);

  useEffect(() => {
    if (!el.current || mapRef.current) return;
    const map = L.map(el.current, { zoomControl: true, attributionControl: true }).setView([10.7769, 106.7009], 12);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map);
    mapRef.current = map;
    layerRef.current = L.layerGroup().addTo(map);
    return () => {
      map.remove();
      mapRef.current = null;
    };
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    const layer = layerRef.current;
    if (!map || !layer) return;
    layer.clearLayers();
    const bounds: L.LatLngExpression[] = [];
    if (path && path.length > 1) {
      L.polyline(path.map((p) => [p.lat, p.lng] as L.LatLngTuple), { color: '#EE4D2D', weight: 4, opacity: 0.8, dashArray: dashedPath ? '6 6' : undefined }).addTo(layer);
    }
    markers.forEach((m) => {
      const color = m.color || '#EE4D2D';
      const icon = L.divIcon({
        className: '',
        html: `<div style="background:${color};color:#fff;border:2px solid #fff;border-radius:9999px;width:26px;height:26px;display:flex;align-items:center;justify-content:center;font:700 11px sans-serif;box-shadow:0 1px 4px rgba(0,0,0,.35)">${escapeHtml(m.text ?? '')}</div>`,
        iconSize: [26, 26],
        iconAnchor: [13, 13],
      });
      const marker = L.marker([m.lat, m.lng], { icon, title: m.label }).addTo(layer);
      marker.bindPopup(escapeHtml(m.popup || m.label).split('\n').join('<br/>'));
      bounds.push([m.lat, m.lng]);
    });
    if (bounds.length === 1) map.setView(bounds[0], 15);
    else if (bounds.length > 1) map.fitBounds(L.latLngBounds(bounds), { padding: [30, 30] });
    setTimeout(() => map.invalidateSize(), 50);
  }, [markers, path, dashedPath]);

  return <div ref={el} style={{ height }} className="w-full overflow-hidden rounded-xl border border-slate-200" />;
}
