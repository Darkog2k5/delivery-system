import { Entity, PrimaryColumn, Column, UpdateDateColumn } from 'typeorm';

@Entity({ name: 'shippers' })
export class ShipperEntity {
  @PrimaryColumn({ name: 'shipper_code', type: 'varchar', length: 32 })
  shipperCode: string;

  @Column({ name: 'full_name', type: 'varchar', length: 120 })
  fullName: string;

  @Column({ name: 'phone', type: 'varchar', length: 20 })
  phone: string;

  @Column({ name: 'hub_code', type: 'varchar', length: 32 })
  hubCode: string;

  @Column({ name: 'vehicle_plate', type: 'varchar', length: 32 })
  vehiclePlate: string;

  @Column({ name: 'is_online', type: 'boolean', default: true })
  isOnline: boolean;

  @Column({ name: 'active_orders_count', type: 'int', default: 0 })
  activeOrdersCount: number;

  @Column({ name: 'cod_holding', type: 'bigint', default: 0 })
  codHolding: number;

  /** UC31: vị trí GPS gần nhất do app/web Shipper gửi lên (chỉ nhận khi đang ONLINE). */
  @Column({ name: 'last_lat', type: 'double', nullable: true })
  lastLat: number | null;

  @Column({ name: 'last_lng', type: 'double', nullable: true })
  lastLng: number | null;

  @Column({ name: 'location_accuracy_m', type: 'int', nullable: true })
  locationAccuracyM: number | null;

  @Column({ name: 'last_location_at', type: 'datetime', nullable: true })
  lastLocationAt: Date | null;

  @UpdateDateColumn({ name: 'updated_at' })
  updatedAt: Date;
}
