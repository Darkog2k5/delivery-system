import { useMemo, useState } from 'react';
import { Navigate } from 'react-router-dom';
import { Download, FileSpreadsheet, Pencil, Plus, Trash2, Upload, Wallet } from 'lucide-react';
import { getStoredUser } from '../services/api';
import { extApi, fmtTime, vnd } from '../services/extendedApi';
import type { BulkResult, CodSummary, PackageTemplate, PackageTemplateInput } from '../types/extended';
import { Alert, Badge, Card, Empty, Field, Modal, Pagination, Stat, Tabs, btnDanger, btnGhost, btnPrimary, errMsg, inputCls, useLoader, usePaged } from '../components/ui';
import { COMPLAINT_TYPE_LABEL } from '../components/shop/ShopModals';

type Tab = 'cod' | 'complaints' | 'templates' | 'bulk';

const COD_TONE: Record<string, string> = { NONE: 'slate', PENDING: 'slate', COLLECTED: 'amber', REMITTED: 'blue', SETTLED: 'green' };
const COD_LABEL: Record<string, string> = { NONE: 'Không COD', PENDING: 'Chờ giao', COLLECTED: 'Shipper đã thu', REMITTED: 'Đã về bưu cục', SETTLED: 'Đã đối soát' };
const SETTLE_LABEL: Record<string, [string, string]> = {
  TRANSFERRED: ['Đã chuyển khoản', 'green'],
  NO_PAYOUT: ['Không phát sinh', 'slate'],
  SHOP_DEBT: ['Shop còn nợ cước', 'red'],
};
export const COMPLAINT_STATUS: Record<string, [string, string]> = {
  OPEN: ['Mới tiếp nhận', 'amber'],
  IN_REVIEW: ['Đang xử lý', 'blue'],
  RESOLVED_COMPENSATED: ['Đã bồi thường', 'green'],
  RESOLVED_REJECTED: ['Từ chối', 'red'],
};

/** UC12 (dòng tiền COD), UC13 (khiếu nại của tôi), UC07 (mẫu hàng + tạo đơn hàng loạt CSV). */
export function ShopFinancePage() {
  const user = getStoredUser();
  const [tab, setTab] = useState<Tab>('cod');
  if (!user) return <Navigate to="/login" replace />;
  if (user.role !== 'ROLE_CUSTOMER') return <Navigate to="/shop" replace />;

  return (
    <div className="mx-auto max-w-7xl space-y-5 px-4 py-7 sm:px-6">
      <div>
        <h1 className="flex items-center gap-2 text-2xl font-bold text-slate-900">
          <Wallet className="h-6 w-6 text-spx-dark" /> Tiền &amp; Tiện ích Shop
        </h1>
        <p className="text-sm text-slate-500">Dòng tiền COD &amp; đối soát · Khiếu nại · Mẫu hàng · Tạo đơn hàng loạt</p>
      </div>
      <Tabs<Tab>
        value={tab}
        onChange={setTab}
        tabs={[
          { key: 'cod', label: 'Dòng tiền COD' },
          { key: 'complaints', label: 'Khiếu nại' },
          { key: 'templates', label: 'Mẫu hàng' },
          { key: 'bulk', label: 'Tạo đơn loạt CSV' },
        ]}
      />
      {tab === 'cod' && <CodTab />}
      {tab === 'complaints' && <ComplaintsTab />}
      {tab === 'templates' && <TemplatesTab />}
      {tab === 'bulk' && <BulkTab />}
    </div>
  );
}

function CodTab() {
  const { data, error, reload, loading } = useLoader(() => extApi.codSummary());
  if (error) return <Alert kind="error">{error}</Alert>;
  if (!data) return <Empty>Đang tải…</Empty>;
  return (
    <div className="space-y-5">
      <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
        <Stat label="COD chờ giao" value={vnd(data.pendingAmount)} />
        <Stat label="Shipper đang giữ" value={vnd(data.collectedAmount)} tone="orange" />
        <Stat label="Đã về bưu cục" value={vnd(data.remittedAmount)} hint={`${data.readyOrderCount} đơn sẵn sàng đối soát`} />
        <Stat label="Đã chuyển cho shop" value={vnd(data.settledAmount)} tone="green" />
        <Stat
          label="Dự kiến kỳ tới"
          value={vnd(data.estimatedNextPayout)}
          tone={data.estimatedNextPayout < 0 ? 'red' : 'green'}
          hint={`trừ cước ${vnd(data.unpaidShippingFees)} · cộng bồi thường ${vnd(data.pendingCompensation)}`}
        />
      </div>
      <Card title="Lịch sử đối soát (chạy tự động hằng ngày)" actions={<button className={btnGhost} onClick={reload} disabled={loading}>Làm mới</button>}>
        {data.settlements.length === 0 ? (
          <Empty>Chưa có kỳ đối soát nào.</Empty>
        ) : (
          <div tabIndex={0} role="region" aria-label="Bảng đối soát" className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="text-[11px] uppercase text-slate-500">
                <tr><th className="py-2">Mã kỳ</th><th>Số đơn</th><th>Tổng COD</th><th>Trừ cước</th><th>Bồi thường</th><th>Thực nhận</th><th>Trạng thái</th><th>Thời gian</th></tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.settlements.map((s) => (
                  <tr key={s.settlementCode}>
                    <td className="py-2 font-mono font-bold">{s.settlementCode}<div className="text-[10px] font-normal text-slate-500">{s.transferRef}</div></td>
                    <td>{s.orderCount}</td>
                    <td>{vnd(s.totalCod)}</td>
                    <td className="text-rose-600">-{vnd(s.totalShippingFee)}</td>
                    <td className="text-emerald-700">+{vnd(s.totalCompensation)}</td>
                    <td className="font-bold">{vnd(s.netAmount)}</td>
                    <td><Badge tone={SETTLE_LABEL[s.status]?.[1]}>{SETTLE_LABEL[s.status]?.[0] || s.status}</Badge></td>
                    <td>{fmtTime(s.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
      <CodOrdersCard orders={data.orders} />
    </div>
  );
}

type CodOrder = CodSummary['orders'][number];
type CodFilter = 'ALL' | 'UNCOLLECTED' | 'COLLECTED' | 'NONE';
type CodSort = 'default' | 'cod_desc' | 'cod_asc' | 'fee_desc' | 'fee_asc';

/** Đã thu tiền = shipper đã thu từ người nhận (kể cả đã nộp bưu cục / đã đối soát). */
const COLLECTED_STATUSES = new Set(['COLLECTED', 'REMITTED', 'SETTLED']);

function CodOrdersCard({ orders }: { orders: CodOrder[] }) {
  const [filter, setFilter] = useState<CodFilter>('ALL');
  const [sort, setSort] = useState<CodSort>('default');

  const rows = useMemo(() => {
    const filtered = orders.filter((o) => {
      if (filter === 'COLLECTED') return COLLECTED_STATUSES.has(o.codStatus);
      if (filter === 'UNCOLLECTED') return o.codStatus === 'PENDING';
      if (filter === 'NONE') return o.codStatus === 'NONE';
      return true;
    });
    if (sort === 'default') return filtered;
    const [key, dir] = sort.split('_') as ['cod' | 'fee', 'asc' | 'desc'];
    const val = (o: CodOrder) => Number(key === 'cod' ? o.codAmount : o.shippingFee) || 0;
    return [...filtered].sort((a, b) => (dir === 'asc' ? val(a) - val(b) : val(b) - val(a)));
  }, [orders, filter, sort]);

  const paged = usePaged(rows, 10, `${filter}|${sort}`);
  const toggleSort = (key: 'cod' | 'fee') => setSort(sort === `${key}_desc` ? `${key}_asc` : `${key}_desc`);
  const arrow = (key: 'cod' | 'fee') => (sort === `${key}_desc` ? ' ↓' : sort === `${key}_asc` ? ' ↑' : '');
  const selCls = 'rounded-lg border border-slate-200 px-2 py-1 text-xs';

  return (
    <Card
      title={`Trạng thái tiền theo vận đơn (${rows.length}${rows.length !== orders.length ? `/${orders.length}` : ''})`}
      actions={
        <>
          <select aria-label="Lọc theo trạng thái COD" value={filter} onChange={(e) => setFilter(e.target.value as CodFilter)} className={selCls}>
            <option value="ALL">Tất cả</option>
            <option value="UNCOLLECTED">Chưa thu tiền COD</option>
            <option value="COLLECTED">Đã thu tiền COD</option>
            <option value="NONE">Không COD</option>
          </select>
          <select aria-label="Sắp xếp" value={sort} onChange={(e) => setSort(e.target.value as CodSort)} className={selCls}>
            <option value="default">Mới nhất</option>
            <option value="cod_desc">COD cao → thấp</option>
            <option value="cod_asc">COD thấp → cao</option>
            <option value="fee_desc">Cước cao → thấp</option>
            <option value="fee_asc">Cước thấp → cao</option>
          </select>
        </>
      }
    >
      {rows.length === 0 ? (
        <Empty>Không có vận đơn phù hợp.</Empty>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[11px] uppercase text-slate-500">
              <tr>
                <th className="py-2">Vận đơn</th>
                <th>Người nhận</th>
                <th><button type="button" className="uppercase hover:text-spx-dark" onClick={() => toggleSort('cod')}>COD{arrow('cod')}</button></th>
                <th><button type="button" className="uppercase hover:text-spx-dark" onClick={() => toggleSort('fee')}>Cước{arrow('fee')}</button></th>
                <th>Tiền COD</th>
                <th>Thanh toán cước</th>
                <th>Kỳ đối soát</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {paged.pageItems.map((o) => (
                <tr key={o.trackingCode}>
                  <td className="py-1.5 font-mono">{o.trackingCode}</td>
                  <td>{o.receiverName}</td>
                  <td>{vnd(o.codAmount)}</td>
                  <td>{vnd(o.shippingFee)}</td>
                  <td><Badge tone={COD_TONE[o.codStatus]}>{COD_LABEL[o.codStatus] || o.codStatus}</Badge></td>
                  <td>{o.paymentStatus === 'PAID' ? <Badge tone="green">Đã TT online</Badge> : <Badge>Trừ khi đối soát</Badge>}</td>
                  <td className="font-mono text-[11px]">{o.settlementCode || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Pagination {...paged} onChange={paged.setPage} />
    </Card>
  );
}

function ComplaintsTab() {
  const { data, error } = useLoader(() => extApi.myComplaints());
  if (error) return <Alert kind="error">{error}</Alert>;
  if (!data) return <Empty>Đang tải…</Empty>;
  return (
    <Card title="Khiếu nại của tôi" actions={<span className="text-xs text-slate-500">Tạo khiếu nại từ nút ⚠ trong danh sách vận đơn ở Cổng Shop</span>}>
      {data.length === 0 ? (
        <Empty>Bạn chưa gửi khiếu nại nào.</Empty>
      ) : (
        <div className="space-y-3">
          {data.map((c) => (
            <div key={c.complaintCode} className="rounded-xl border border-slate-200 p-3 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="font-mono font-bold">{c.complaintCode} · {c.trackingCode}</div>
                <Badge tone={COMPLAINT_STATUS[c.status]?.[1]}>{COMPLAINT_STATUS[c.status]?.[0]}</Badge>
              </div>
              <div className="mt-1 font-semibold text-slate-700">{COMPLAINT_TYPE_LABEL[c.complaintType]} · yêu cầu {vnd(c.requestedAmount)} (tối đa {vnd(c.maxCompensation)})</div>
              <div className="mt-1 text-slate-600">{c.description}</div>
              {c.resolutionNote && (
                <div className="mt-2 rounded-lg bg-slate-50 p-2 text-slate-700">
                  <b>Phản hồi:</b> {c.resolutionNote}
                  {c.compensationAmount ? <> · Bồi thường <b className="text-emerald-700">{vnd(c.compensationAmount)}</b>{c.settlementCode ? ` (kỳ ${c.settlementCode})` : ' — cộng vào kỳ đối soát tới'}</> : null}
                </div>
              )}
              <div className="mt-1 text-[10px] text-slate-500">Gửi {fmtTime(c.createdAt)}{c.resolvedAt ? ` · xử lý ${fmtTime(c.resolvedAt)}` : ''}</div>
            </div>
          ))}
        </div>
      )}
    </Card>
  );
}

/** Khớp TemplateBulkService.MAX_TEMPLATES_PER_SHOP ở order-service. */
const MAX_TEMPLATES = 30;
const EMPTY_TEMPLATE: PackageTemplateInput = { name: '', itemName: '', weightGram: 500, lengthCm: 20, widthCm: 15, heightCm: 10, codAmount: 0, note: '' };

function TemplatesTab() {
  const { data, error, reload } = useLoader(() => extApi.templates());
  const [editing, setEditing] = useState<{ id?: number; body: PackageTemplateInput } | null>(null);
  const paged = usePaged(data, 10);
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);

  const save = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing) return;
    try {
      if (editing.id) await extApi.updateTemplate(editing.id, editing.body);
      else await extApi.createTemplate(editing.body);
      setMsg({ kind: 'success', text: `Đã lưu mẫu "${editing.body.name}"` });
      setEditing(null);
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const remove = async (t: PackageTemplate) => {
    if (!window.confirm(`Xóa mẫu "${t.name}"?`)) return;
    try {
      await extApi.deleteTemplate(t.id);
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  const set = (k: keyof PackageTemplateInput, v: string | number) => editing && setEditing({ ...editing, body: { ...editing.body, [k]: v } });

  return (
    <Card
      title={`Mẫu hàng hóa (${data?.length ?? 0}/${MAX_TEMPLATES})`}
      actions={<button className={btnPrimary} onClick={() => setEditing({ body: { ...EMPTY_TEMPLATE } })}><Plus className="h-4 w-4" /> Thêm mẫu</button>}
    >
      {msg && <div className="mb-3"><Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert></div>}
      {error && <Alert kind="error">{error}</Alert>}
      {data && data.length === 0 && <Empty>Chưa có mẫu nào. Lưu các kiện hàng hay gửi để tạo đơn nhanh và dùng trong file CSV (cột template).</Empty>}
      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
        {paged.pageItems.map((t) => (
          <div key={t.id} className="rounded-xl border border-slate-200 p-3 text-xs">
            <div className="flex items-center justify-between">
              <b className="text-sm">{t.name}</b>
              <div className="flex gap-1">
                <button type="button" className={btnGhost} aria-label={`Sửa mẫu ${t.name}`} onClick={() => setEditing({ id: t.id, body: { name: t.name, itemName: t.itemName, weightGram: t.weightGram, lengthCm: t.lengthCm, widthCm: t.widthCm, heightCm: t.heightCm, codAmount: t.codAmount ?? 0, note: t.note ?? '' } })}><Pencil className="h-3 w-3" /></button>
                <button type="button" className={btnDanger} aria-label={`Xóa mẫu ${t.name}`} onClick={() => remove(t)}><Trash2 className="h-3 w-3" /></button>
              </div>
            </div>
            <div className="mt-1 text-slate-600">{t.itemName}</div>
            <div className="text-slate-500">{t.weightGram}g · {t.lengthCm}×{t.widthCm}×{t.heightCm} cm{t.codAmount ? ` · COD ${vnd(t.codAmount)}` : ''}</div>
          </div>
        ))}
      </div>
      <Pagination {...paged} onChange={paged.setPage} />
      {editing && (
        <Modal title={editing.id ? 'Sửa mẫu hàng' : 'Thêm mẫu hàng'} onClose={() => setEditing(null)}>
          <form onSubmit={save} className="grid grid-cols-2 gap-3 text-sm">
            <div className="col-span-2"><Field label="Tên mẫu"><input required maxLength={60} value={editing.body.name} onChange={(e) => set('name', e.target.value)} className={inputCls} /></Field></div>
            <div className="col-span-2"><Field label="Tên hàng"><input required maxLength={255} value={editing.body.itemName} onChange={(e) => set('itemName', e.target.value)} className={inputCls} /></Field></div>
            <Field label="Khối lượng (g)"><input type="number" min={1} value={editing.body.weightGram} onChange={(e) => set('weightGram', Number(e.target.value))} className={inputCls} /></Field>
            <Field label="COD mặc định (đ)"><input type="number" min={0} step={1000} value={editing.body.codAmount ?? 0} onChange={(e) => set('codAmount', Number(e.target.value))} className={inputCls} /></Field>
            <Field label="Dài (cm)"><input type="number" min={1} value={editing.body.lengthCm} onChange={(e) => set('lengthCm', Number(e.target.value))} className={inputCls} /></Field>
            <Field label="Rộng (cm)"><input type="number" min={1} value={editing.body.widthCm} onChange={(e) => set('widthCm', Number(e.target.value))} className={inputCls} /></Field>
            <Field label="Cao (cm)"><input type="number" min={1} value={editing.body.heightCm} onChange={(e) => set('heightCm', Number(e.target.value))} className={inputCls} /></Field>
            <Field label="Ghi chú"><input maxLength={255} value={editing.body.note ?? ''} onChange={(e) => set('note', e.target.value)} className={inputCls} /></Field>
            <button type="submit" className={`${btnPrimary} col-span-2`}>Lưu mẫu</button>
          </form>
        </Modal>
      )}
    </Card>
  );
}

function BulkTab() {
  const user = getStoredUser();
  const [csv, setCsv] = useState('');
  const [fileName, setFileName] = useState<string | null>(null);
  const [sender, setSender] = useState({ senderAddress: user?.defaultAddress || '120 Lê Lợi', senderDistrict: 'Quận 1' });
  const [result, setResult] = useState<BulkResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const downloadSample = async () => {
    try {
      const text = await extApi.bulkSample();
      const url = URL.createObjectURL(new Blob([text], { type: 'text/csv;charset=utf-8' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = 'spx-mau-tao-don-hang-loat.csv';
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(errMsg(err));
    }
  };

  const onFile = (f: File | undefined) => {
    if (!f) return;
    setFileName(f.name);
    setResult(null);
    f.text().then(setCsv);
  };

  const run = async (dryRun: boolean) => {
    setBusy(true);
    setError(null);
    try {
      const r = await extApi.bulkImport({ csvContent: csv, ...sender, dryRun });
      setResult(r);
    } catch (err) {
      setError(errMsg(err));
      setResult(null);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-5">
      <Card
        title={<span className="flex items-center gap-2"><FileSpreadsheet className="h-5 w-5 text-spx-dark" /> Tạo đơn hàng loạt từ file CSV</span>}
        actions={<button className={btnGhost} onClick={downloadSample}><Download className="h-3.5 w-3.5" /> Tải file mẫu</button>}
      >
        <div className="grid gap-4 md:grid-cols-3">
          <Field label="Địa chỉ lấy hàng"><input value={sender.senderAddress} onChange={(e) => setSender({ ...sender, senderAddress: e.target.value })} className={inputCls} /></Field>
          <Field label="Quận/Huyện lấy hàng"><input value={sender.senderDistrict} onChange={(e) => setSender({ ...sender, senderDistrict: e.target.value })} className={inputCls} /></Field>
          <Field label="File CSV (UTF-8, tối đa 200 dòng)">
            <label className="mt-1 flex cursor-pointer items-center gap-2 rounded-xl border border-dashed border-slate-300 px-3 py-2 text-sm text-slate-600 focus-within:border-spx-orange hover:border-spx-orange">
              <Upload className="h-4 w-4" /> {fileName || 'Chọn file .csv'}
              <input type="file" accept=".csv,text/csv" aria-label="Chọn file CSV" className="sr-only" onChange={(e) => onFile(e.target.files?.[0])} />
            </label>
          </Field>
        </div>
        <textarea
          aria-label="Nội dung CSV"
          rows={6}
          value={csv}
          onChange={(e) => {
            setCsv(e.target.value);
            setResult(null);
          }}
          placeholder="Hoặc dán nội dung CSV vào đây (dòng đầu là tiêu đề cột)…"
          className={`${inputCls} mt-4 font-mono text-xs`}
        />
        <div className="mt-3 flex flex-wrap gap-2">
          <button className={btnGhost} disabled={busy || !csv.trim()} onClick={() => run(true)}>1. Kiểm tra &amp; xem trước</button>
          <button
            className={btnPrimary}
            disabled={busy || !result || !result.dryRun || result.errors.length > 0 || result.validRows === 0}
            onClick={() => run(false)}
          >
            2. Tạo {result?.validRows || 0} vận đơn
          </button>
        </div>
        {error && <div className="mt-3"><Alert kind="error">{error}</Alert></div>}
      </Card>

      {result && (
        <Card title={result.dryRun ? 'Kết quả kiểm tra' : `Đã tạo ${result.created.length} vận đơn`}>
          <div className="mb-3 grid grid-cols-2 gap-3 md:grid-cols-4">
            <Stat label="Tổng dòng" value={result.totalRows} />
            <Stat label="Hợp lệ" value={result.validRows} tone="green" />
            <Stat label="Lỗi" value={result.errors.length} tone={result.errors.length ? 'red' : 'slate'} />
            <Stat label="Tổng cước" value={vnd(result.totalShippingFee)} hint={`COD ${vnd(result.totalCodAmount)}`} />
          </div>
          {result.errors.length > 0 && (
            <div className="mb-3 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-700">
              <b>Sửa các lỗi sau rồi kiểm tra lại (hệ thống chỉ tạo khi toàn bộ file hợp lệ):</b>
              <ul className="mt-1 list-disc pl-5">
                {result.errors.map((e, i) => (
                  <li key={i}>Dòng {e.row} · <b>{e.field}</b>: {e.message}</li>
                ))}
              </ul>
            </div>
          )}
          <div tabIndex={0} role="region" aria-label="Bảng xem trước đơn" className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="text-[11px] uppercase text-slate-500">
                <tr><th className="py-2">Dòng</th><th>Người nhận</th><th>Quận</th><th>Hàng</th><th>KL</th><th>COD</th><th>Cước</th><th>Mẫu</th><th>Mã vận đơn</th></tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {result.preview.map((p, i) => (
                  <tr key={p.row}>
                    <td className="py-1.5">{p.row}</td>
                    <td>{p.receiverName}<div className="text-[10px] text-slate-500">{p.receiverPhone}</div></td>
                    <td>{p.receiverDistrict}</td>
                    <td>{p.itemName}</td>
                    <td>{p.weightGram}g</td>
                    <td>{vnd(p.codAmount)}</td>
                    <td>{vnd(p.shippingFee)}</td>
                    <td>{p.template || '—'}</td>
                    <td className="font-mono font-bold">{result.created[i]?.trackingCode || '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </div>
  );
}
