import { Column, CreateDateColumn, Entity, PrimaryColumn } from 'typeorm';

export const REMITTANCE_STATUS = {
  SUBMITTED: 'SUBMITTED',
  CONFIRMED: 'CONFIRMED',
  REJECTED: 'REJECTED',
} as const;

/** UC22: Phiếu nộp tiền COD cuối ca của Shipper, chờ Admin (thủ quỹ bưu cục) xác nhận. */
@Entity({ name: 'cod_remittances' })
export class CodRemittanceEntity {
  @PrimaryColumn({ name: 'remittance_code', type: 'varchar', length: 32 })
  remittanceCode: string;

  @Column({ name: 'shipper_code', type: 'varchar', length: 32 })
  shipperCode: string;

  @Column({ name: 'shipper_name', type: 'varchar', length: 120 })
  shipperName: string;

  @Column({ name: 'hub_code', type: 'varchar', length: 32 })
  hubCode: string;

  @Column({ name: 'amount', type: 'bigint' })
  amount: number;

  @Column({ name: 'order_count', type: 'int' })
  orderCount: number;

  /** Danh sách mã vận đơn (JSON array). */
  @Column({ name: 'tracking_codes', type: 'text' })
  trackingCodes: string;

  @Column({ name: 'status', type: 'varchar', length: 16 })
  status: string;

  @Column({ name: 'note', type: 'varchar', length: 255, nullable: true })
  note: string | null;

  @CreateDateColumn({ name: 'submitted_at' })
  submittedAt: Date;

  @Column({ name: 'reviewed_by', type: 'varchar', length: 32, nullable: true })
  reviewedBy: string | null;

  @Column({ name: 'reviewed_at', type: 'datetime', nullable: true })
  reviewedAt: Date | null;

  @Column({ name: 'review_note', type: 'varchar', length: 255, nullable: true })
  reviewNote: string | null;
}
