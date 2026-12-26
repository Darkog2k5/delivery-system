import { useState } from 'react';
import { Pencil, Plus, Trash2 } from 'lucide-react';
import { spxApi } from '../../services/api';
import { extApi } from '../../services/extendedApi';
import type { HubInput, HubWithStats } from '../../types/extended';
import { Alert, Badge, Card, Field, Modal, Pagination, btnDanger, btnGhost, btnPrimary, errMsg, inputCls, useLoader, usePaged } from '../../components/ui';

const EMPTY: HubInput = { hubCode: 'HUB-', hubName: '', district: '', address: '', lat: 10.7769, lng: 106.7009 };

/** UC25: Quản lý bưu cục (Hub) và điều chuyển tài xế giữa các bưu cục. */
export function HubsSection() {
  const hubs = useLoader(() => extApi.hubs());
  const dash = useLoader(() => spxApi.getDispatchDashboard());
  const [editing, setEditing] = useState<{ mode: 'create' | 'edit'; body: HubInput } | null>(null);
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);
  const [transfer, setTransfer] = useState<Record<string, { hubCode: string; vehiclePlate: string }>>({});
  const shippersPaged = usePaged(dash.data?.shippers, 10);

  const refresh = () => {
    hubs.reload();
    dash.reload();
  };

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing) return;
    const body = { ...editing.body, lat: Number(editing.body.lat), lng: Number(editing.body.lng) };
    try {
      if (editing.mode === 'create') await extApi.createHub({ ...body, hubCode: body.hubCode?.trim().toUpperCase() });
      else await extApi.updateHub(body.hubCode!, { hubName: body.hubName, district: body.district, address: body.address, lat: body.lat, lng: body.lng });
      setMsg({ kind: 'success', text: `Đã lưu bưu cục ${body.hubCode}` });
      setEditing(null);
      refresh();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const remove = async (h: HubWithStats) => {
    if (!window.confirm(`Xóa bưu cục ${h.hubCode}?`)) return;
    try {
      await extApi.deleteHub(h.hubCode);
      setMsg({ kind: 'success', text: `Đã xóa ${h.hubCode}` });
      refresh();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const saveShipper = async (code: string) => {
    const t = transfer[code];
    if (!t) return;
    try {
      await extApi.updateShipper(code, { hubCode: t.hubCode || undefined, vehiclePlate: t.vehiclePlate || undefined });
      setMsg({ kind: 'success', text: `Đã cập nhật tài xế ${code}` });
      setTransfer(({ [code]: _, ...rest }) => rest);
      refresh();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const set = (k: keyof HubInput, v: string) => editing && setEditing({ ...editing, body: { ...editing.body, [k]: v } });

  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      <Card title="Bưu cục / Trạm trung chuyển" actions={<button className={btnPrimary} onClick={() => setEditing({ mode: 'create', body: { ...EMPTY } })}><Plus className="h-4 w-4" /> Thêm bưu cục</button>}>
        {hubs.error && <Alert kind="error">{hubs.error}</Alert>}
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[11px] uppercase text-slate-500">
              <tr><th className="py-2">Mã</th><th>Tên</th><th>Địa chỉ</th><th>Tọa độ</th><th>Tài xế</th><th>Đơn đang xử lý</th><th /></tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {hubs.data?.map((h) => (
                <tr key={h.hubCode}>
                  <td className="py-2 font-mono font-bold">{h.hubCode}</td>
                  <td>{h.hubName}</td>
                  <td>{h.address}, {h.district}</td>
                  <td className="font-mono text-[11px]">{Number(h.lat).toFixed(4)}, {Number(h.lng).toFixed(4)}</td>
                  <td>{h.shipperCount} <span className="text-emerald-600">({h.onlineShippers} online)</span></td>
                  <td>{h.activeOrders > 0 ? <Badge tone="amber">{h.activeOrders}</Badge> : 0}</td>
                  <td className="text-right">
                    <div className="inline-flex gap-1">
                      <button type="button" className={btnGhost} aria-label={`Sửa bưu cục ${h.hubCode}`} onClick={() => setEditing({ mode: 'edit', body: { hubCode: h.hubCode, hubName: h.hubName, district: h.district, address: h.address, lat: h.lat, lng: h.lng } })}><Pencil className="h-3 w-3" /></button>
                      <button type="button" className={btnDanger} aria-label={`Xóa bưu cục ${h.hubCode}`} onClick={() => remove(h)} title="Chỉ xóa được khi không còn tài xế và đơn đang xử lý"><Trash2 className="h-3 w-3" /></button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>

      <Card title="Điều chuyển tài xế giữa bưu cục">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[11px] uppercase text-slate-500">
              <tr><th className="py-2">Tài xế</th><th>Trạng thái</th><th>Đơn đang giữ</th><th>Bưu cục</th><th>Biển số</th><th /></tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {shippersPaged.pageItems.map((s) => {
                const t = transfer[s.shipperCode] || { hubCode: s.hubCode, vehiclePlate: s.vehiclePlate };
                const dirty = !!transfer[s.shipperCode];
                return (
                  <tr key={s.shipperCode}>
                    <td className="py-2"><b>{s.fullName}</b><div className="font-mono text-[10px] text-slate-500">{s.shipperCode}</div></td>
                    <td>{s.isOnline ? <Badge tone="green">Online</Badge> : <Badge>Offline</Badge>}</td>
                    <td>{s.activeOrdersCount}</td>
                    <td>
                      <select aria-label={`Bưu cục của ${s.shipperCode}`} value={t.hubCode} onChange={(e) => setTransfer({ ...transfer, [s.shipperCode]: { ...t, hubCode: e.target.value } })} className="rounded-lg border border-slate-200 px-2 py-1">
                        {hubs.data?.map((h) => <option key={h.hubCode} value={h.hubCode}>{h.hubCode}</option>)}
                      </select>
                    </td>
                    <td><input aria-label={`Biển số xe của ${s.shipperCode}`} value={t.vehiclePlate || ''} onChange={(e) => setTransfer({ ...transfer, [s.shipperCode]: { ...t, vehiclePlate: e.target.value } })} className="w-28 rounded-lg border border-slate-200 px-2 py-1 font-mono" /></td>
                    <td className="text-right"><button className={btnGhost} disabled={!dirty} onClick={() => saveShipper(s.shipperCode)}>Lưu</button></td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        <Pagination {...shippersPaged} onChange={shippersPaged.setPage} />
        <p className="mt-2 text-[11px] text-slate-500">Chỉ điều chuyển được tài xế không còn đơn đang xử lý (ERR_SHIPPER_BUSY).</p>
      </Card>

      {editing && (
        <Modal title={editing.mode === 'create' ? 'Thêm bưu cục' : `Sửa ${editing.body.hubCode}`} onClose={() => setEditing(null)}>
          <form onSubmit={save} className="grid grid-cols-2 gap-3 text-sm">
            <Field label="Mã bưu cục (HUB-XXX)"><input required disabled={editing.mode === 'edit'} value={editing.body.hubCode} onChange={(e) => set('hubCode', e.target.value.toUpperCase())} className={inputCls} /></Field>
            <Field label="Quận/Huyện"><input required value={editing.body.district} onChange={(e) => set('district', e.target.value)} className={inputCls} /></Field>
            <div className="col-span-2"><Field label="Tên bưu cục"><input required value={editing.body.hubName} onChange={(e) => set('hubName', e.target.value)} className={inputCls} /></Field></div>
            <div className="col-span-2"><Field label="Địa chỉ"><input required value={editing.body.address} onChange={(e) => set('address', e.target.value)} className={inputCls} /></Field></div>
            <Field label="Vĩ độ (8–24)"><input required type="number" step="0.000001" value={editing.body.lat} onChange={(e) => set('lat', e.target.value)} className={inputCls} /></Field>
            <Field label="Kinh độ (102–110)"><input required type="number" step="0.000001" value={editing.body.lng} onChange={(e) => set('lng', e.target.value)} className={inputCls} /></Field>
            <button type="submit" className={`${btnPrimary} col-span-2`}>Lưu</button>
          </form>
        </Modal>
      )}
    </div>
  );
}
