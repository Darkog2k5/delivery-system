import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { makeOrder } from '../testing/fixtures';

const PNG = Buffer.from('89504E470D0A1A0A0000000D4948445200000001000000010806000000', 'hex');

describe('UC33 – ảnh xác nhận giao hàng', () => {
  const uploadDir = fs.mkdtempSync(path.join(os.tmpdir(), 'spx-proof-'));
  let ProofService: typeof import('./proof.service').ProofService;
  let detectImageType: typeof import('./proof.service').detectImageType;

  beforeAll(async () => {
    process.env.UPLOAD_DIR = uploadDir;
    ({ ProofService, detectImageType } = await import('./proof.service'));
  });
  afterAll(() => fs.rmSync(uploadDir, { recursive: true, force: true }));

  async function build() {
    const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
    await orderRepo.save(makeOrder('SPXOUT', 'OUT_FOR_DELIVERY', 'SHIPPER_01'));
    await orderRepo.save(makeOrder('SPXNEW', 'CREATED'));
    return { orderRepo, service: new ProofService(orderRepo as any) };
  }

  it('detects image types by magic bytes', () => {
    expect(detectImageType(PNG)).toBe('png');
    expect(detectImageType(Buffer.from('FFD8FFE000104A464946000101', 'hex'))).toBe('jpg');
    expect(detectImageType(Buffer.from('RIFF0000WEBPVP8 ', 'ascii'))).toBe('webp');
    expect(detectImageType(Buffer.from('<?php echo 1; ?>', 'ascii'))).toBeNull();
  });

  it('stores a real file for the assigned shipper and links it to the order', async () => {
    const { service, orderRepo } = await build();
    const res = await service.uploadProof('SPXOUT', { buffer: PNG, mimetype: 'image/png', size: PNG.length }, 'SHIPPER_01', 'ROLE_SHIPPER');
    expect(res.proofImageUrl).toMatch(/^\/api\/dispatch\/proofs\/SPXOUT-\d{13}-[a-f0-9]{8}\.png$/);
    const fileName = res.proofImageUrl.split('/').pop()!;
    expect(fs.existsSync(path.join(uploadDir, 'proofs', fileName))).toBe(true);
    expect((await orderRepo.findOneBy({ trackingCode: 'SPXOUT' }))!.proofImageUrl).toBe(res.proofImageUrl);
    expect(service.resolveProof(fileName).contentType).toBe('image/png');
  });

  it('rejects other shippers, wrong states, fake images and path traversal', async () => {
    const { service } = await build();
    const photo = { buffer: PNG, mimetype: 'image/png', size: PNG.length };
    await expect(service.uploadProof('SPXOUT', photo, 'SHIPPER_02', 'ROLE_SHIPPER')).rejects.toMatchObject({
      response: { errorCode: 'ERR_NOT_ASSIGNED_SHIPPER' },
    });
    await expect(service.uploadProof('SPXNEW', photo, 'ADMIN_01', 'ROLE_ADMIN')).rejects.toMatchObject({
      response: { errorCode: 'ERR_INVALID_STATE_FOR_PROOF' },
    });
    const fake = Buffer.from('this is not an image at all');
    await expect(
      service.uploadProof('SPXOUT', { buffer: fake, mimetype: 'image/png', size: fake.length }, 'SHIPPER_01'),
    ).rejects.toMatchObject({ response: { errorCode: 'ERR_PROOF_INVALID_TYPE' } });
    await expect(service.uploadProof('SPXOUT', undefined, 'SHIPPER_01')).rejects.toMatchObject({
      response: { errorCode: 'ERR_PROOF_FILE_REQUIRED' },
    });
    expect(() => service.resolveProof('../../etc/passwd')).toThrow();
  });
});
