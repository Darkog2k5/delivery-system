import { Column, CreateDateColumn, Entity, PrimaryGeneratedColumn } from 'typeorm';

/** UC23: Nhật ký tác nghiệp của Shipper (lấy hàng / giao thành công / giao thất bại) để thống kê thu nhập & hiệu suất. */
@Entity({ name: 'delivery_logs' })
export class DeliveryLogEntity {
  @PrimaryGeneratedColumn({ name: 'id' })
  id: number;

  @Column({ name: 'tracking_code', type: 'varchar', length: 32 })
  trackingCode: string;

  @Column({ name: 'shipper_code', type: 'varchar', length: 32 })
  shipperCode: string;

  /** PICKED_UP | DELIVERED | FAILED */
  @Column({ name: 'action', type: 'varchar', length: 16 })
  action: string;

  @Column({ name: 'cod_amount', type: 'bigint', default: 0 })
  codAmount: number;

  @Column({ name: 'shipping_fee', type: 'bigint', default: 0 })
  shippingFee: number;

  @Column({ name: 'earning', type: 'bigint', default: 0 })
  earning: number;

  @CreateDateColumn({ name: 'occurred_at' })
  occurredAt: Date;
}
