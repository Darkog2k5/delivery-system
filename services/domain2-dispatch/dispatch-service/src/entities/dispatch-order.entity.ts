import {
  Entity,
  PrimaryColumn,
  Column,
  CreateDateColumn,
  UpdateDateColumn,
} from 'typeorm';

@Entity({ name: 'dispatch_orders' })
export class DispatchOrderEntity {
  @PrimaryColumn({ name: 'tracking_code', type: 'varchar', length: 32 })
  trackingCode: string;

  @Column({ name: 'customer_code', type: 'varchar', length: 32 })
  customerCode: string;

  @Column({ name: 'sender_name', type: 'varchar', length: 120 })
  senderName: string;

  @Column({ name: 'sender_phone', type: 'varchar', length: 20 })
  senderPhone: string;

  @Column({ name: 'sender_address', type: 'varchar', length: 255 })
  senderAddress: string;

  @Column({ name: 'sender_district', type: 'varchar', length: 80 })
  senderDistrict: string;

  @Column({ name: 'receiver_name', type: 'varchar', length: 120 })
  receiverName: string;

  @Column({ name: 'receiver_phone', type: 'varchar', length: 20 })
  receiverPhone: string;

  @Column({ name: 'receiver_address', type: 'varchar', length: 255 })
  receiverAddress: string;

  @Column({ name: 'receiver_district', type: 'varchar', length: 80 })
  receiverDistrict: string;

  @Column({ name: 'item_name', type: 'varchar', length: 200 })
  itemName: string;

  @Column({ name: 'shipping_fee', type: 'bigint', default: 0 })
  shippingFee: number;

  @Column({ name: 'cod_amount', type: 'bigint', default: 0 })
  codAmount: number;

  @Column({ name: 'hub_code', type: 'varchar', length: 32 })
  hubCode: string;

  @Column({ name: 'destination_hub_code', type: 'varchar', length: 32, nullable: true })
  destinationHubCode: string | null;

  @Column({ name: 'transfer_status', type: 'varchar', length: 24, nullable: true })
  transferStatus: string | null;

  @Column({ name: 'transfer_carrier', type: 'varchar', length: 120, nullable: true })
  transferCarrier: string | null;

  @Column({ name: 'redelivery_at', type: 'datetime', nullable: true })
  redeliveryAt: Date | null;

  @Column({
    name: 'assigned_shipper_code',
    type: 'varchar',
    length: 32,
    nullable: true,
  })
  assignedShipperCode: string | null;

  @Column({
    name: 'assigned_shipper_name',
    type: 'varchar',
    length: 120,
    nullable: true,
  })
  assignedShipperName: string | null;

  @Column({ name: 'order_status', type: 'varchar', length: 32 })
  orderStatus: string;

  @Column({ name: 'delivery_attempts', type: 'int', default: 0 })
  deliveryAttempts: number;

  @Column({ name: 'fail_reason', type: 'varchar', length: 255, nullable: true })
  failReason: string | null;

  @Column({
    name: 'proof_image_url',
    type: 'varchar',
    length: 255,
    nullable: true,
  })
  proofImageUrl: string | null;

  @Column({
    name: 'receiver_signature',
    type: 'varchar',
    length: 120,
    nullable: true,
  })
  receiverSignature: string | null;

  @Column({ name: 'cod_collected', type: 'boolean', default: false })
  codCollected: boolean;

  @Column({
    name: 'estimated_delivery_from',
    type: 'varchar',
    length: 32,
    nullable: true,
  })
  estimatedDeliveryFrom: string | null;

  @Column({
    name: 'estimated_delivery_to',
    type: 'varchar',
    length: 32,
    nullable: true,
  })
  estimatedDeliveryTo: string | null;

  @Column({
    name: 'route_type',
    type: 'varchar',
    length: 32,
    nullable: true,
  })
  routeType: string | null;

  /** UC22: tiền COD của đơn đã được Shipper nộp và Admin xác nhận. */
  @Column({ name: 'cod_remitted', type: 'boolean', default: false })
  codRemitted: boolean;

  /** UC22: phiếu nộp tiền đang chứa đơn này (null = chưa nộp). */
  @Column({ name: 'remittance_code', type: 'varchar', length: 32, nullable: true })
  remittanceCode: string | null;

  /**
   * UC19: tọa độ lấy / giao. Lúc nhận đơn lưu tọa độ xấp xỉ theo quận, sau đó Geocoding Service
   * (Domain 6) bổ sung tọa độ thật chạy nền – xem *GeoAccuracy.
   */
  @Column({ name: 'sender_lat', type: 'double', nullable: true })
  senderLat: number | null;

  @Column({ name: 'sender_lng', type: 'double', nullable: true })
  senderLng: number | null;

  @Column({ name: 'receiver_lat', type: 'double', nullable: true })
  receiverLat: number | null;

  @Column({ name: 'receiver_lng', type: 'double', nullable: true })
  receiverLng: number | null;

  /** EXACT = tọa độ thật từ Geocoding Service; APPROXIMATE / null = xấp xỉ trong quận. */
  @Column({ name: 'sender_geo_accuracy', type: 'varchar', length: 16, nullable: true })
  senderGeoAccuracy: string | null;

  @Column({ name: 'receiver_geo_accuracy', type: 'varchar', length: 16, nullable: true })
  receiverGeoAccuracy: string | null;

  @Column({ name: 'delivered_at', type: 'datetime', nullable: true })
  deliveredAt: Date | null;

  @CreateDateColumn({ name: 'created_at' })
  createdAt: Date;

  @UpdateDateColumn({ name: 'updated_at' })
  updatedAt: Date;
}
