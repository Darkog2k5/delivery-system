import {
  Body,
  Controller,
  ForbiddenException,
  Get,
  Headers,
  HttpCode,
  HttpStatus,
  Param,
  Patch,
  Post,
  Query,
} from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  AssignShipperDto,
  AutoAssignDto,
  AutoAssignSettingsDto,
  DeliverConfirmDto,
  FailDeliveryDto,
  PickupConfirmDto,
  ShipperStatusDto,
  TransitUpdateDto,
  TransferStartDto,
  ConfirmOriginDto,
  DeliveryAssignmentDto,
  RedeliveryDto,
  UpdateOrderStatusDto,
} from '../dto/dispatch.dto';
import { DispatchService } from '../services/dispatch.service';
import { HubService } from '../services/hub.service';
import { AutoAssignService } from '../services/auto-assign.service';

@ApiTags('Dispatch & Operations (Domain 2)')
@Controller('api/dispatch')
export class DispatchController {
  constructor(
    private readonly dispatchService: DispatchService,
    private readonly hubService: HubService,
    private readonly autoAssignService: AutoAssignService,
  ) {}

  @Get('health')
  @ApiOperation({ summary: 'Health check for Dispatch Service' })
  health() {
    return { service: 'dispatch-service', status: 'UP' };
  }

  @Get('dashboard')
  @ApiOperation({ summary: 'UC26: Master Dashboard & Order Filtering' })
  getDashboard(
    @Query('status') status?: string,
    @Query('hubCode') hubCode?: string,
    @Query('search') search?: string,
  ) {
    return this.dispatchService.getDashboard({ status, hubCode, search });
  }

  @Get('hubs')
  @ApiOperation({ summary: 'UC25: List Hubs / Sorting Centers (kèm số tài xế & đơn đang xử lý)' })
  listHubs() {
    return this.hubService.listHubsWithStats();
  }

  @Get('shippers')
  @ApiOperation({ summary: 'List all Shippers' })
  listShippers() {
    return this.dispatchService.listShippers();
  }

  @Post('assign')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC26: Assign Order to Shipper (CREATED -> WAITING_FOR_PICKUP)' })
  assignShipper(
    @Body() dto: AssignShipperDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.dispatchService.assignShipper(dto, userCode);
  }

  @Post('assign/:trackingCode/transfer')
  @HttpCode(HttpStatus.OK)
  startTransfer(@Param('trackingCode') trackingCode: string, @Body() dto: TransferStartDto, @Headers('x-user-code') userCode?: string) {
    return this.dispatchService.startTransfer(trackingCode, dto, userCode);
  }

  @Post('assign/:trackingCode/origin')
  @HttpCode(HttpStatus.OK)
  confirmOrigin(@Param('trackingCode') trackingCode: string, @Body() dto: ConfirmOriginDto, @Headers('x-user-code') userCode?: string) {
    return this.dispatchService.confirmOrigin(trackingCode, dto, userCode);
  }

  @Post('assign/:trackingCode/receive')
  @HttpCode(HttpStatus.OK)
  receiveTransfer(@Param('trackingCode') trackingCode: string, @Headers('x-user-code') userCode?: string) {
    return this.dispatchService.receiveTransfer(trackingCode, userCode);
  }

  @Post('assign/:trackingCode/delivery')
  @HttpCode(HttpStatus.OK)
  assignDelivery(@Param('trackingCode') trackingCode: string, @Body() dto: DeliveryAssignmentDto, @Headers('x-user-code') userCode?: string) {
    return this.dispatchService.assignDelivery(trackingCode, dto, userCode);
  }

  @Post('assign/:trackingCode/redelivery')
  @HttpCode(HttpStatus.OK)
  scheduleRedelivery(@Param('trackingCode') trackingCode: string, @Body() dto: RedeliveryDto, @Headers('x-user-code') userCode?: string) {
    return this.dispatchService.scheduleRedelivery(trackingCode, dto, userCode);
  }

  @Get('assign/auto/settings')
  @ApiOperation({ summary: 'UC26+: Xem cấu hình tự động gán đơn (Admin)' })
  getAutoAssignSettings() {
    return this.autoAssignService.getSettings();
  }

  @Patch('assign/auto/settings')
  @ApiOperation({ summary: 'UC26+: Bật/tắt tự động gán khi có đơn mới, đặt giới hạn đơn mỗi tài xế (Admin)' })
  updateAutoAssignSettings(
    @Body() dto: AutoAssignSettingsDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.autoAssignService.updateSettings(dto, userCode);
  }

  @Post('assign/auto/preview')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC26+: Xem trước gợi ý gán đơn CREATED (không thay đổi dữ liệu)' })
  previewAutoAssign(@Body() dto: AutoAssignDto) {
    return this.autoAssignService.preview(dto || {});
  }

  @Post('assign/auto')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC26+: Admin bấm "Tự động gán" – gán đơn CREATED cho tài xế ONLINE cùng bưu cục, ít đơn nhất, gần nhất' })
  runAutoAssign(
    @Body() dto: AutoAssignDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.autoAssignService.run(dto || {}, userCode);
  }

  @Get('shipper/profile')
  @ApiOperation({ summary: 'UC16: Get Shipper Profile & Online Status' })
  getShipperProfile(
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-name') userName?: string,
    @Headers('x-user-phone') userPhone?: string,
    @Headers('x-user-hub') userHub?: string,
    @Query('shipperCode') queryCode?: string,
  ) {
    const code = queryCode || userCode || 'SHIPPER_01';
    return this.dispatchService.getOrCreateShipperProfile(
      code,
      userName,
      userPhone,
      userHub,
    );
  }

  @Patch('shipper/status')
  @ApiOperation({ summary: 'UC16: Toggle Shipper Online / Offline Status' })
  updateShipperStatus(
    @Body() dto: ShipperStatusDto,
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-name') userName?: string,
    @Headers('x-user-phone') userPhone?: string,
    @Headers('x-user-hub') userHub?: string,
  ) {
    return this.dispatchService.updateShipperOnlineStatus(
      userCode || 'SHIPPER_01',
      dto.isOnline,
      userName,
      userPhone,
      userHub,
    );
  }

  @Get('shipper/orders')
  @ApiOperation({ summary: 'UC17: List Assigned Orders for Shipper' })
  getShipperOrders(
    @Headers('x-user-code') userCode?: string,
    @Query('shipperCode') queryCode?: string,
    @Query('status') status?: string,
    @Query('tab') tab?: string,
  ) {
    const code = queryCode || userCode || 'SHIPPER_01';
    return this.dispatchService.getShipperOrders(code, status, tab);
  }

  @Post('orders/:trackingCode/pickup')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC18: Confirm Pickup with Barcode Scan (WAITING_FOR_PICKUP -> PICKED_UP)' })
  confirmPickup(
    @Param('trackingCode') trackingCode: string,
    @Body() dto: PickupConfirmDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.dispatchService.confirmPickup(trackingCode, dto || {}, userCode);
  }

  @Post('orders/:trackingCode/transit')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Advance order to IN_TRANSIT or OUT_FOR_DELIVERY' })
  advanceTransit(
    @Param('trackingCode') trackingCode: string,
    @Body() dto: TransitUpdateDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.dispatchService.advanceTransit(trackingCode, dto || {}, userCode);
  }

  @Post('orders/:trackingCode/deliver')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC20: Confirm Delivery Success (OUT_FOR_DELIVERY -> DELIVERED)' })
  confirmDelivery(
    @Param('trackingCode') trackingCode: string,
    @Body() dto: DeliverConfirmDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.dispatchService.confirmDelivery(trackingCode, dto || {}, userCode);
  }

  @Post('orders/:trackingCode/fail')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'UC21: Report Delivery Failure with Mandatory Reason (OUT_FOR_DELIVERY -> FAILED)' })
  reportFailure(
    @Param('trackingCode') trackingCode: string,
    @Body() dto: FailDeliveryDto,
    @Headers('x-user-code') userCode?: string,
  ) {
    return this.dispatchService.reportFailure(trackingCode, dto, userCode);
  }

  @Patch('orders/:trackingCode/status')
  @ApiOperation({ summary: 'Update Order Status with Strict State Machine Validation' })
  updateStatus(
    @Param('trackingCode') trackingCode: string,
    @Body() dto: UpdateOrderStatusDto,
    @Headers('x-user-code') userCode?: string,
    @Headers('x-user-role') userRole?: string,
  ) {
    if (userRole !== 'ROLE_ADMIN') {
      throw new ForbiddenException('Chỉ quản trị viên được cập nhật trạng thái thủ công');
    }
    return this.dispatchService.updateStatusValidated(trackingCode, dto, userCode);
  }

  @Post('internal/events')
  @ApiOperation({ summary: 'Internal event receiver for HTTP fallback mode' })
  async receiveInternalEvent(@Body() event: Record<string, any>) {
    if (event?.eventType === 'order.created') {
      await this.dispatchService.handleOrderCreatedEvent(event);
    } else if (event?.eventType === 'order.cancelled') {
      await this.dispatchService.handleOrderCancelledEvent(event);
    } else if (event?.eventType === 'order.eta.recalculated') {
      await this.dispatchService.handleEtaRecalculatedEvent(event);
    }
    return { received: true };
  }
}
