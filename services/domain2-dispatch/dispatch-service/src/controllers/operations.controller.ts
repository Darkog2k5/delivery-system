import {
  Body,
  Controller,
  Delete,
  Get,
  Headers,
  HttpCode,
  HttpStatus,
  Param,
  Patch,
  Post,
  Put,
  Query,
  Res,
  UploadedFile,
  UseInterceptors,
} from '@nestjs/common';
import { FileInterceptor } from '@nestjs/platform-express';
import { ApiConsumes, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Response } from 'express';
import {
  ConfirmRemittanceDto,
  CreateHubDto,
  InternalShipperProfileDto,
  InternalShipperSyncDto,
  RejectRemittanceDto,
  RemitCodDto,
  ShipperLocationDto,
  UpdateHubDto,
  UpdateShipperDto,
} from '../dto/dispatch.dto';
import { CodService } from '../services/cod.service';
import { HubService } from '../services/hub.service';
import { MAX_PROOF_BYTES, ProofService, UploadedPhoto } from '../services/proof.service';
import { ShipperInsightsService } from '../services/shipper-insights.service';

/** Admin được xem dữ liệu của tài xế bất kỳ qua ?shipperCode=, tài xế chỉ xem của chính mình. */
function resolveShipperCode(role?: string, userCode?: string, queryCode?: string): string {
  if (role === 'ROLE_ADMIN' && queryCode) return queryCode;
  return userCode || queryCode || 'SHIPPER_01';
}

@ApiTags('Dispatch – Mở rộng (UC19, UC22, UC23, UC25, UC31, UC33)')
@Controller('api/dispatch')
export class OperationsController {
  constructor(
    private readonly hubService: HubService,
    private readonly codService: CodService,
    private readonly insights: ShipperInsightsService,
    private readonly proofService: ProofService,
  ) {}

  // ----------------------------- UC25: Hub -----------------------------
  @Post('hubs')
  @ApiOperation({ summary: 'UC25: Thêm bưu cục / Hub' })
  createHub(@Body() dto: CreateHubDto) {
    return this.hubService.createHub(dto);
  }

  @Put('hubs/:hubCode')
  @ApiOperation({ summary: 'UC25: Sửa thông tin bưu cục' })
  updateHub(@Param('hubCode') hubCode: string, @Body() dto: UpdateHubDto) {
    return this.hubService.updateHub(hubCode, dto);
  }

  @Delete('hubs/:hubCode')
  @ApiOperation({ summary: 'UC25: Xóa bưu cục (chặn nếu còn tài xế / đơn đang xử lý)' })
  deleteHub(@Param('hubCode') hubCode: string) {
    return this.hubService.deleteHub(hubCode);
  }

  @Patch('shippers/:shipperCode')
  @ApiOperation({ summary: 'UC25: Điều chuyển tài xế sang Hub khác / cập nhật biển số' })
  updateShipper(@Param('shipperCode') shipperCode: string, @Body() dto: UpdateShipperDto) {
    return this.hubService.updateShipper(shipperCode, dto);
  }

  @Post('internal/shippers')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Nội bộ: đồng bộ Shipper vừa được duyệt từ User Service' })
  syncShipper(@Body() dto: InternalShipperSyncDto) {
    return this.hubService.syncApprovedShipper(dto);
  }

  @Post('internal/shippers/:shipperCode/profile')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Nội bộ (UC04): đồng bộ họ tên / SĐT tài xế vừa sửa ở User Service' })
  syncShipperProfile(@Param('shipperCode') shipperCode: string, @Body() dto: InternalShipperProfileDto) {
    return this.hubService.syncShipperProfile(shipperCode, dto);
  }

  // ----------------------------- UC22: COD -----------------------------
  @Get('shipper/cod')
  @ApiOperation({ summary: 'UC22: Tiền COD đang giữ & các đơn chưa nộp của tài xế' })
  getShipperCod(
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-role') role?: string,
    @Query('shipperCode') queryCode?: string,
  ) {
    return this.codService.getShipperCodOverview(resolveShipperCode(role, userCode, queryCode));
  }

  @Post('shipper/cod/remit')
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({ summary: 'UC22: Tài xế lập phiếu nộp tiền COD cuối ca' })
  remitCod(@Body() dto: RemitCodDto, @Headers('x-user-code') userCode?: string) {
    return this.codService.submitRemittance(userCode || 'SHIPPER_01', dto || {});
  }

  @Get('cod/remittances')
  @ApiOperation({ summary: 'UC22: Admin xem các phiếu nộp tiền COD' })
  listRemittances(@Query('status') status?: string, @Query('shipperCode') shipperCode?: string) {
    return this.codService.listRemittances({ status, shipperCode });
  }

  @Patch('cod/remittances/:code/confirm')
  @ApiOperation({ summary: 'UC22: Admin xác nhận đã nhận đủ tiền COD' })
  confirmRemittance(
    @Param('code') code: string,
    @Body() dto: ConfirmRemittanceDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.codService.confirmRemittance(code, dto, userCode);
  }

  @Patch('cod/remittances/:code/reject')
  @ApiOperation({ summary: 'UC22: Admin từ chối phiếu nộp (lệch tiền...)' })
  rejectRemittance(
    @Param('code') code: string,
    @Body() dto: RejectRemittanceDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.codService.rejectRemittance(code, dto, userCode);
  }

  // ------------------------ UC23: Thống kê thu nhập ------------------------
  @Get('shipper/stats')
  @ApiOperation({ summary: 'UC23: Thống kê thu nhập & hiệu suất theo ngày' })
  getStats(
    @Query('days') days?: string,
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-role') role?: string,
    @Query('shipperCode') queryCode?: string,
  ) {
    return this.insights.getStats(resolveShipperCode(role, userCode, queryCode), days);
  }

  // ------------------------ UC19 / UC31: Lộ trình & GPS ------------------------
  @Get('shipper/route')
  @ApiOperation({ summary: 'UC19: Danh sách điểm giao / lấy theo lộ trình tối ưu' })
  getRoute(
    @Query('type') type?: string,
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-role') role?: string,
    @Query('shipperCode') queryCode?: string,
  ) {
    return this.insights.getOptimizedRoute(resolveShipperCode(role, userCode, queryCode), type || 'delivery');
  }

  @Post('shipper/location')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC31: Tài xế gửi vị trí GPS hiện tại' })
  updateLocation(@Body() dto: ShipperLocationDto, @Headers('x-user-code') userCode?: string) {
    return this.insights.updateLocation(userCode || 'SHIPPER_01', dto);
  }

  @Get('public/orders/:trackingCode/shipper-location')
  @ApiOperation({ summary: 'UC31: Vị trí tài xế khi khách tra cứu (công khai, chỉ khi đang giao)' })
  publicShipperLocation(@Param('trackingCode') trackingCode: string) {
    return this.insights.getPublicShipperLocation(trackingCode);
  }

  // ------------------------ UC33: Ảnh xác nhận giao hàng ------------------------
  @Post('orders/:trackingCode/proof')
  @HttpCode(HttpStatus.CREATED)
  @ApiConsumes('multipart/form-data')
  @UseInterceptors(FileInterceptor('photo', { limits: { fileSize: MAX_PROOF_BYTES + 1 } }))
  @ApiOperation({ summary: 'UC33: Tải lên ảnh xác nhận giao hàng (multipart, trường photo)' })
  uploadProof(
    @Param('trackingCode') trackingCode: string,
    @UploadedFile() file: UploadedPhoto | undefined,
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-role') role?: string,
  ) {
    return this.proofService.uploadProof(trackingCode, file, userCode, role);
  }

  @Get('proofs/:fileName')
  @ApiOperation({ summary: 'UC33: Xem ảnh xác nhận giao hàng (cần đăng nhập)' })
  getProof(@Param('fileName') fileName: string, @Res() res: Response) {
    const { filePath, contentType } = this.proofService.resolveProof(fileName);
    res.setHeader('Content-Type', contentType);
    res.setHeader('Cache-Control', 'private, max-age=86400');
    res.sendFile(filePath);
  }
}
