import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { Type } from 'class-transformer';
import {
  ArrayMaxSize,
  IsArray,
  IsBoolean,
  IsInt,
  IsNotEmpty,
  IsNumber,
  IsOptional,
  IsString,
  Matches,
  Max,
  MaxLength,
  Min,
} from 'class-validator';

export class AssignShipperDto {
  @ApiProperty({ example: 'SPX20260501001' })
  @IsString()
  @IsNotEmpty({ message: 'Mã vận đơn không được để trống' })
  trackingCode: string;

  @ApiProperty({ example: 'SHIPPER_01' })
  @IsString()
  @IsNotEmpty({ message: 'Mã tài xế không được để trống' })
  shipperCode: string;

  @ApiPropertyOptional({ example: 'HUB-Q1' })
  @IsOptional()
  @IsString()
  hubCode?: string;
}

export class AutoAssignDto {
  @ApiPropertyOptional({ example: 'HUB-Q1', description: 'Chỉ gán đơn của bưu cục này (bỏ trống = tất cả)' })
  @IsOptional()
  @IsString()
  hubCode?: string;

  @ApiPropertyOptional({ example: ['SPX20260501001'], description: 'Chỉ gán các đơn này (bỏ trống = mọi đơn CREATED)' })
  @IsOptional()
  @IsArray()
  @ArrayMaxSize(500)
  @IsString({ each: true })
  trackingCodes?: string[];
}

export class AutoAssignSettingsDto {
  @ApiPropertyOptional({ example: false, description: 'Tự động gán ngay khi Shop tạo đơn (mặc định tắt)' })
  @IsOptional()
  @IsBoolean({ message: 'enabled phải là boolean' })
  enabled?: boolean;

  @ApiPropertyOptional({ example: 20, description: 'Số đơn tối đa một tài xế được giữ cùng lúc' })
  @IsOptional()
  @Type(() => Number)
  @IsInt({ message: 'Giới hạn đơn phải là số nguyên' })
  @Min(1, { message: 'Giới hạn đơn tối thiểu là 1' })
  @Max(100, { message: 'Giới hạn đơn tối đa là 100' })
  maxActiveOrders?: number;
}

export class ShipperStatusDto {
  @ApiProperty({ example: true })
  @IsBoolean({ message: 'Trạng thái isOnline phải là boolean' })
  isOnline: boolean;
}

export class PickupConfirmDto {
  @ApiPropertyOptional({ example: 'SPX20260501003' })
  @IsOptional()
  @IsString()
  scannedBarcode?: string;

  @ApiPropertyOptional({ example: 'Đã kiểm tra nguyên vẹn kiện hàng' })
  @IsOptional()
  @IsString()
  note?: string;
}

export class TransitUpdateDto {
  @ApiPropertyOptional({ example: 'OUT_FOR_DELIVERY' })
  @IsOptional()
  @IsString()
  targetStatus?: string;

  @ApiPropertyOptional({ example: 'HUB-TD' })
  @IsOptional()
  @IsString()
  hubCode?: string;

  @ApiPropertyOptional({ example: 'Kiện hàng đang được giao đến người nhận' })
  @IsOptional()
  @IsString()
  note?: string;
}

export class TransferStartDto {
  @IsString()
  @IsNotEmpty()
  @MaxLength(32)
  destinationHubCode: string;

  @IsString()
  @IsNotEmpty()
  @MaxLength(120)
  carrier: string;
}

export class ConfirmOriginDto {
  @IsString()
  @IsNotEmpty()
  @MaxLength(32)
  destinationHubCode: string;
}

export class DeliveryAssignmentDto {
  @IsString()
  @IsNotEmpty()
  @MaxLength(32)
  shipperCode: string;
}

export class RedeliveryDto extends DeliveryAssignmentDto {
  @IsString()
  @IsNotEmpty()
  scheduledAt: string;
}

export class DeliverConfirmDto {
  @ApiPropertyOptional({ example: 'https://storage.spx.local/proof/SPX20260501006.jpg' })
  @IsOptional()
  @IsString()
  proofImageUrl?: string;

  @ApiPropertyOptional({ example: 'Nguyễn Văn Nhận' })
  @IsOptional()
  @IsString()
  receiverSignature?: string;

  @ApiPropertyOptional({ example: true })
  @IsOptional()
  @IsBoolean()
  codCollected?: boolean;

  @ApiPropertyOptional({ example: 'Giao tận tay người nhận' })
  @IsOptional()
  @IsString()
  note?: string;
}

export class FailDeliveryDto {
  @ApiProperty({ example: 'Không liên lạc được với người nhận' })
  @IsString()
  @IsNotEmpty({ message: 'Vui lòng nhập lý do giao thất bại' })
  reason: string;

  @ApiPropertyOptional({ example: 'Đã gọi 3 cuộc không bắt máy' })
  @IsOptional()
  @IsString()
  note?: string;
}

export class UpdateOrderStatusDto {
  @ApiProperty({ example: 'DELIVERED' })
  @IsString()
  @IsNotEmpty({ message: 'Trạng thái mục tiêu không được để trống' })
  targetStatus: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  reason?: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  hubCode?: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  shipperCode?: string;
}

// ---------------------------------------------------------------------------
// UC25: Quản lý Hub / bưu cục & hồ sơ tài xế
// ---------------------------------------------------------------------------
export class UpdateHubDto {
  @ApiProperty({ example: 'Bưu cục Quận 7' })
  @IsString()
  @IsNotEmpty({ message: 'Tên bưu cục không được để trống' })
  @MaxLength(120, { message: 'Tên bưu cục tối đa 120 ký tự' })
  hubName: string;

  @ApiProperty({ example: 'Quận 7' })
  @IsString()
  @IsNotEmpty({ message: 'Quận/Huyện của bưu cục không được để trống' })
  @MaxLength(80)
  district: string;

  @ApiProperty({ example: '25 Nguyễn Thị Thập, Quận 7, TP. Hồ Chí Minh' })
  @IsString()
  @IsNotEmpty({ message: 'Địa chỉ bưu cục không được để trống' })
  @MaxLength(255)
  address: string;

  @ApiProperty({ example: 10.734 })
  @Type(() => Number)
  @IsNumber({}, { message: 'Vĩ độ (lat) phải là số' })
  @Min(8, { message: 'Vĩ độ phải nằm trong lãnh thổ Việt Nam (8 – 24)' })
  @Max(24, { message: 'Vĩ độ phải nằm trong lãnh thổ Việt Nam (8 – 24)' })
  lat: number;

  @ApiProperty({ example: 106.7218 })
  @Type(() => Number)
  @IsNumber({}, { message: 'Kinh độ (lng) phải là số' })
  @Min(102, { message: 'Kinh độ phải nằm trong lãnh thổ Việt Nam (102 – 110)' })
  @Max(110, { message: 'Kinh độ phải nằm trong lãnh thổ Việt Nam (102 – 110)' })
  lng: number;
}

export class CreateHubDto extends UpdateHubDto {
  @ApiProperty({ example: 'HUB-Q7' })
  @IsString()
  @Matches(/^HUB-[A-Z0-9]{2,10}$/, {
    message: 'Mã bưu cục phải có dạng HUB-XXX (chữ in hoa/số, 2–10 ký tự sau HUB-)',
  })
  hubCode: string;
}

export class UpdateShipperDto {
  @ApiPropertyOptional({ example: 'HUB-TD' })
  @IsOptional()
  @IsString()
  hubCode?: string;

  @ApiPropertyOptional({ example: '59X1-123.45' })
  @IsOptional()
  @IsString()
  @Matches(/^[0-9]{2}[A-Z][A-Z0-9]?-[0-9]{3}\.?[0-9]{2}$/, {
    message: 'Biển số xe không hợp lệ (ví dụ 59X1-123.45)',
  })
  vehiclePlate?: string;
}

/** Nội bộ: User Service đồng bộ hồ sơ Shipper vừa được Admin duyệt (UC24 → UC25). */
export class InternalShipperSyncDto {
  @IsString()
  @IsNotEmpty()
  shipperCode: string;

  @IsString()
  @IsNotEmpty()
  fullName: string;

  @IsOptional()
  @IsString()
  phone?: string;

  @IsOptional()
  @IsString()
  hubCode?: string;
}

/** Nội bộ (UC04): User Service báo tài xế vừa sửa hồ sơ. */
export class InternalShipperProfileDto {
  @IsString()
  @IsNotEmpty()
  @MaxLength(100)
  fullName: string;

  @IsOptional()
  @IsString()
  @MaxLength(20)
  phone?: string;
}

// ---------------------------------------------------------------------------
// UC31: Gửi vị trí GPS
// ---------------------------------------------------------------------------
export class ShipperLocationDto {
  @ApiProperty({ example: 10.7769 })
  @Type(() => Number)
  @IsNumber({}, { message: 'Vĩ độ (lat) phải là số' })
  lat: number;

  @ApiProperty({ example: 106.7009 })
  @Type(() => Number)
  @IsNumber({}, { message: 'Kinh độ (lng) phải là số' })
  lng: number;

  @ApiPropertyOptional({ example: 15 })
  @IsOptional()
  @Type(() => Number)
  @IsNumber()
  @Min(0)
  accuracy?: number;
}

// ---------------------------------------------------------------------------
// UC22: Nộp tiền COD cuối ca
// ---------------------------------------------------------------------------
export class RemitCodDto {
  @ApiPropertyOptional({ example: 'Nộp tiền mặt tại quầy HUB-Q1 ca chiều' })
  @IsOptional()
  @IsString()
  @MaxLength(255)
  note?: string;
}

export class ConfirmRemittanceDto {
  @ApiProperty({ example: 640000 })
  @Type(() => Number)
  @IsInt({ message: 'Số tiền thực nhận phải là số nguyên (VNĐ)' })
  @Min(0)
  receivedAmount: number;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  @MaxLength(255)
  note?: string;
}

export class RejectRemittanceDto {
  @ApiProperty({ example: 'Thiếu 50.000đ so với phiếu nộp' })
  @IsString()
  @IsNotEmpty({ message: 'Vui lòng nhập lý do từ chối phiếu nộp tiền' })
  @MaxLength(255)
  note: string;
}
