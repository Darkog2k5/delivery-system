import { Column, Entity, PrimaryColumn, UpdateDateColumn } from 'typeorm';

/** Cấu hình vận hành của Miền 2 dạng khóa – giá trị (vd: bật/tắt tự động gán đơn). */
@Entity({ name: 'dispatch_settings' })
export class DispatchSettingEntity {
  @PrimaryColumn({ name: 'setting_key', type: 'varchar', length: 64 })
  settingKey: string;

  @Column({ name: 'setting_value', type: 'varchar', length: 255 })
  settingValue: string;

  @Column({ name: 'updated_by', type: 'varchar', length: 32, nullable: true })
  updatedBy: string | null;

  @UpdateDateColumn({ name: 'updated_at' })
  updatedAt: Date;
}
