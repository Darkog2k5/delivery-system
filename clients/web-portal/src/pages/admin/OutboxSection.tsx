import { Fragment, useState } from 'react';
import { RotateCw } from 'lucide-react';
import { extApi, fmtTime } from '../../services/extendedApi';
import { Alert, Badge, Card, Empty, Pagination, Stat, btnGhost, errMsg, useLoader, usePaged } from '../../components/ui';

/** UC32: Nhật ký gửi SMS/Email (nhà cung cấp mô phỏng) — xem log từng lần thử và gửi lại tin lỗi. */
export function OutboxSection() {
  const [channel, setChannel] = useState('');
  const [status, setStatus] = useState('');
  const [code, setCode] = useState('');
  const { data, error, reload } = useLoader(() => extApi.outbox({ channel, status, trackingCode: code.trim() }), [channel, status]);
  const [open, setOpen] = useState<string | null>(null);
  const paged = usePaged(data?.items, 10, `${channel}|${status}`);
  const [msg, setMsg] = useState<{ kind: 'error' | 'success'; text: string } | null>(null);

  const retry = async (id: string) => {
    try {
      const m = await extApi.retryOutbox(id);
      setMsg({ kind: m.status === 'SENT' ? 'success' : 'error', text: m.status === 'SENT' ? `Gửi lại thành công (${m.providerMessageId})` : `Gửi lại thất bại: ${m.lastError}` });
      reload();
    } catch (err) {
      setMsg({ kind: 'error', text: errMsg(err) });
    }
  };

  return (
    <div className="space-y-5">
      {msg && <Alert kind={msg.kind} onClose={() => setMsg(null)}>{msg.text}</Alert>}
      {data && (
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          <Stat label="Tổng (đang lọc)" value={data.summary.total} />
          <Stat label="Đã gửi" value={data.summary.sent} tone="green" />
          <Stat label="Đang chờ / retry" value={data.summary.pending} tone="orange" />
          <Stat label="Thất bại" value={data.summary.failed} tone="red" />
        </div>
      )}
      <Card
        title="Nhật ký SMS / Email"
        actions={
          <form
            onSubmit={(e) => {
              e.preventDefault();
              reload();
            }}
            className="flex flex-wrap gap-2"
          >
            <select aria-label="Lọc theo kênh gửi" value={channel} onChange={(e) => setChannel(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs">
              <option value="">Mọi kênh</option><option value="SMS">SMS</option><option value="EMAIL">Email</option>
            </select>
            <select aria-label="Lọc theo trạng thái gửi" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-lg border border-slate-200 px-2 py-1 text-xs">
              <option value="">Mọi trạng thái</option><option value="SENT">Đã gửi</option><option value="PENDING">Đang chờ</option><option value="FAILED">Thất bại</option>
            </select>
            <input aria-label="Mã vận đơn" value={code} onChange={(e) => setCode(e.target.value)} placeholder="Mã vận đơn" className="w-32 rounded-lg border border-slate-200 px-2 py-1 text-xs" />
            <button type="submit" className={btnGhost}>Lọc</button>
          </form>
        }
      >
        {error && <Alert kind="error">{error}</Alert>}
        {data && data.items.length === 0 && <Empty>Chưa có tin nhắn nào.</Empty>}
        {data && data.items.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead className="text-[11px] uppercase text-slate-500"><tr><th className="py-2">Kênh</th><th>Người nhận</th><th>Nội dung</th><th>Vận đơn</th><th>Trạng thái</th><th>Lần thử</th><th>Tạo lúc</th><th /></tr></thead>
              <tbody className="divide-y divide-slate-100">
                {paged.pageItems.map((m) => (
                  <Fragment key={m.messageId}>
                    <tr className="cursor-pointer hover:bg-slate-50" onClick={() => setOpen(open === m.messageId ? null : m.messageId)}>
                      <td className="py-2"><Badge tone={m.channel === 'SMS' ? 'blue' : 'orange'}>{m.channel}</Badge></td>
                      <td className="font-mono"><button type="button" aria-expanded={open === m.messageId} aria-label={`Xem chi tiết tin gửi ${m.recipient || m.targetUserCode || m.messageId}`} onClick={(e) => { e.stopPropagation(); setOpen(open === m.messageId ? null : m.messageId); }} className="hover:underline">{m.recipient || '—'}</button><div className="text-[10px] text-slate-500">{m.targetUserCode || m.category}</div></td>
                      <td className="max-w-md truncate" title={m.body}>{m.subject ? <b>{m.subject}: </b> : null}{m.body}</td>
                      <td className="font-mono">{m.trackingCode || '—'}</td>
                      <td><Badge tone={m.status === 'SENT' ? 'green' : m.status === 'FAILED' ? 'red' : 'amber'}>{m.status}</Badge>{m.lastError && <div className="text-[10px] text-rose-600">{m.lastError}</div>}</td>
                      <td>{m.attempts}/{m.maxAttempts}</td>
                      <td>{fmtTime(m.createdAt)}</td>
                      <td className="text-right">
                        {m.status === 'FAILED' && m.recipient && (
                          <button className={btnGhost} onClick={(e) => { e.stopPropagation(); retry(m.messageId); }}><RotateCw className="h-3 w-3" /> Gửi lại</button>
                        )}
                      </td>
                    </tr>
                    {open === m.messageId && (
                      <tr>
                        <td colSpan={8} className="bg-slate-50 px-3 py-2">
                          <pre className="whitespace-pre-wrap text-[11px] text-slate-700">{m.body}</pre>
                          <div className="mt-2 space-y-0.5">
                            {m.logs.map((l, i) => (
                              <div key={i} className={`text-[11px] ${l.success ? 'text-emerald-700' : 'text-rose-700'}`}>
                                #{l.attempt} · {fmtTime(l.at)} · {l.provider} · {l.success ? 'OK' : l.errorCode} — {l.detail}
                              </div>
                            ))}
                            {m.providerMessageId && <div className="text-[11px] text-slate-500">Provider ID: {m.providerMessageId}</div>}
                          </div>
                        </td>
                      </tr>
                    )}
                  </Fragment>
                ))}
              </tbody>
            </table>
            <Pagination {...paged} onChange={paged.setPage} />
          </div>
        )}
      </Card>
    </div>
  );
}
