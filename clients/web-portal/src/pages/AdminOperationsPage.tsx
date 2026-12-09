import { useState } from 'react';
import { Navigate, useSearchParams } from 'react-router-dom';
import { Settings2 } from 'lucide-react';
import { getStoredUser } from '../services/api';
import { Tabs } from '../components/ui';
import { HubsSection } from './admin/HubsSection';
import { CodSection } from './admin/CodSection';
import { ComplaintsSection, RatingsSection } from './admin/ComplaintsSection';
import { FeeReportSection, SettlementSection } from './admin/FinanceSection';
import { OutboxSection } from './admin/OutboxSection';

type Tab = 'hubs' | 'cod' | 'complaints' | 'ratings' | 'fees' | 'settlement' | 'outbox';
const TABS: { key: Tab; label: string }[] = [
  { key: 'hubs', label: 'Bưu cục (UC25)' },
  { key: 'cod', label: 'Thu COD tài xế (UC22)' },
  { key: 'settlement', label: 'Đối soát (UC29)' },
  { key: 'complaints', label: 'Khiếu nại (UC27)' },
  { key: 'ratings', label: 'Đánh giá (UC14)' },
  { key: 'fees', label: 'Bảng giá & Báo cáo (UC28)' },
  { key: 'outbox', label: 'Nhật ký SMS/Email (UC32)' },
];

/** Trang vận hành dành cho Admin, gom các nghiệp vụ hậu kiểm. */
export function AdminOperationsPage() {
  const user = getStoredUser();
  const [params, setParams] = useSearchParams();
  const initial = (params.get('tab') as Tab) || 'hubs';
  const [tab, setTab] = useState<Tab>(TABS.some((t) => t.key === initial) ? initial : 'hubs');
  if (!user) return <Navigate to="/login" replace />;
  if (user.role !== 'ROLE_ADMIN') return <Navigate to="/" replace />;

  const change = (t: Tab) => {
    setTab(t);
    setParams({ tab: t }, { replace: true });
  };

  return (
    <div className="mx-auto max-w-7xl space-y-5 px-4 py-7 sm:px-6">
      <div>
        <h1 className="flex items-center gap-2 text-2xl font-bold text-slate-900">
          <Settings2 className="h-6 w-6 text-spx-orange" /> Vận hành hệ thống
        </h1>
        <p className="text-sm text-slate-500">Bưu cục · Dòng tiền COD · Khiếu nại · Bảng giá · Báo cáo · Thông báo</p>
      </div>
      <Tabs<Tab> tabs={TABS} value={tab} onChange={change} />
      {tab === 'hubs' && <HubsSection />}
      {tab === 'cod' && <CodSection />}
      {tab === 'settlement' && <SettlementSection />}
      {tab === 'complaints' && <ComplaintsSection />}
      {tab === 'ratings' && <RatingsSection />}
      {tab === 'fees' && <FeeReportSection />}
      {tab === 'outbox' && <OutboxSection />}
    </div>
  );
}
