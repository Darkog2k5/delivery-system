import {
  BadRequestException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { randomBytes } from 'crypto';
import * as fs from 'fs';
import * as path from 'path';
import { Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';

export interface UploadedPhoto {
  buffer: Buffer;
  mimetype: string;
  size: number;
  originalname?: string;
}

export const MAX_PROOF_BYTES = 5 * 1024 * 1024;
const FILE_NAME_PATTERN = /^[A-Z0-9]+-\d{13}-[a-f0-9]{8}\.(jpg|png|webp)$/;

/** Nhận diện định dạng ảnh theo chữ ký nhị phân (không tin phần mở rộng / mimetype client gửi). */
export function detectImageType(buf: Buffer): 'jpg' | 'png' | 'webp' | null {
  if (!buf || buf.length < 12) return null;
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'jpg';
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47) return 'png';
  if (buf.toString('ascii', 0, 4) === 'RIFF' && buf.toString('ascii', 8, 12) === 'WEBP') return 'webp';
  return null;
}

const CONTENT_TYPES: Record<string, string> = {
  jpg: 'image/jpeg',
  png: 'image/png',
  webp: 'image/webp',
};

/**
 * UC33: Lưu trữ ảnh xác nhận giao hàng (Proof of Delivery).
 * Ảnh được lưu trên volume của Dispatch Service (UPLOAD_DIR), chỉ tài xế được gán đơn
 * (hoặc Admin) mới tải lên được và chỉ khi đơn đang đi giao.
 */
@Injectable()
export class ProofService {
  private readonly uploadDir = path.resolve(
    process.env.UPLOAD_DIR || path.join(process.cwd(), '.uploads'),
    'proofs',
  );

  constructor(
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
  ) {}

  async uploadProof(trackingCode: string, file: UploadedPhoto | undefined, actorCode?: string, actorRole?: string) {
    const order = await this.orderRepo.findOneBy({ trackingCode: trackingCode.trim() });
    if (!order) {
      throw new NotFoundException({
        message: `Không tìm thấy vận đơn ${trackingCode}`,
        errorCode: 'ERR_ORDER_NOT_FOUND',
      });
    }
    if (actorRole !== 'ROLE_ADMIN' && actorCode !== order.assignedShipperCode) {
      throw new ForbiddenException({
        message: 'Chỉ tài xế được giao đơn này mới được tải ảnh xác nhận',
        errorCode: 'ERR_NOT_ASSIGNED_SHIPPER',
      });
    }
    if (order.orderStatus !== WAYBILL_STATUS.OUT_FOR_DELIVERY) {
      throw new BadRequestException({
        message: `Chỉ tải ảnh xác nhận khi đơn đang đi giao (hiện tại: ${order.orderStatus})`,
        errorCode: 'ERR_INVALID_STATE_FOR_PROOF',
      });
    }
    if (!file || !file.buffer || file.size === 0) {
      throw new BadRequestException({
        message: 'Vui lòng chọn ảnh xác nhận giao hàng (trường photo)',
        errorCode: 'ERR_PROOF_FILE_REQUIRED',
        field: 'photo',
      });
    }
    if (file.size > MAX_PROOF_BYTES) {
      throw new BadRequestException({
        message: 'Ảnh vượt quá dung lượng tối đa 5MB',
        errorCode: 'ERR_PROOF_TOO_LARGE',
        field: 'photo',
      });
    }
    const ext = detectImageType(file.buffer);
    if (!ext) {
      throw new BadRequestException({
        message: 'Tệp tải lên không phải ảnh JPG/PNG/WEBP hợp lệ',
        errorCode: 'ERR_PROOF_INVALID_TYPE',
        field: 'photo',
      });
    }

    fs.mkdirSync(this.uploadDir, { recursive: true });
    const fileName = `${order.trackingCode}-${Date.now()}-${randomBytes(4).toString('hex')}.${ext}`;
    fs.writeFileSync(path.join(this.uploadDir, fileName), file.buffer);

    order.proofImageUrl = `/api/dispatch/proofs/${fileName}`;
    await this.orderRepo.save(order);
    return {
      trackingCode: order.trackingCode,
      proofImageUrl: order.proofImageUrl,
      sizeBytes: file.size,
      contentType: CONTENT_TYPES[ext],
    };
  }

  /** Trả về đường dẫn file ảnh (đã chặn path traversal bằng mẫu tên file cố định). */
  resolveProof(fileName: string): { filePath: string; contentType: string } {
    if (!FILE_NAME_PATTERN.test(fileName)) {
      throw new BadRequestException({ message: 'Tên tệp ảnh không hợp lệ', errorCode: 'ERR_INVALID_FILE_NAME' });
    }
    const filePath = path.join(this.uploadDir, fileName);
    if (!fs.existsSync(filePath)) {
      throw new NotFoundException({ message: 'Không tìm thấy ảnh xác nhận', errorCode: 'ERR_PROOF_NOT_FOUND' });
    }
    const ext = fileName.split('.').pop() as string;
    return { filePath, contentType: CONTENT_TYPES[ext] };
  }
}
