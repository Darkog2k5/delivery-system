import { BadRequestException, Injectable, NotFoundException } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';
import {
  routeAlgorithmName,
  GeoPoint,
  SERVICE_MINUTES_PER_STOP,
  approximateCoordinates,
  googleMapsDirectionsUrl,
  googleMapsPointUrl,
  navigationAddress,
  isInsideVietnam,
  optimizeRoute,
  pathLengthKm,
  round2,
} from '../domain/geo';
import { optimizeRouteByDeadline, parseEtaDeadline } from '../domain/route-deadline';
import { fetchRoadMatrix, fetchRoadRoute } from '../common/routing-client';
import { EARNING_RULES, lastNDaysVn, startOfVnDay, vnDateKey } from '../domain/shipper-earnings';
import { ShipperLocationDto } from '../dto/dispatch.dto';
import { needsEnrichment, scheduleEnrichment } from '../common/geo-enrichment';

/** Vị trí GPS cũ hơn mốc này không còn dùng làm điểm xuất phát / hiển thị cho khách. */
const LOCATION_FRESH_MINUTES = 30;

@Injectable()
export class ShipperInsightsService {
  constructor(
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
    @InjectRepository(ShipperEntity)
    private readonly shipperRepo: Repository<ShipperEntity>,
    @InjectRepository(HubEntity)
    private readonly hubRepo: Repository<HubEntity>,
    @InjectRepository(DeliveryLogEntity)
    private readonly logRepo: Repository<DeliveryLogEntity>,
  ) {}

  // -------------------------------------------------------------------------
  // UC23: Thống kê thu nhập & hiệu suất theo ngày
  // -------------------------------------------------------------------------
  async getStats(shipperCode: string, daysParam?: string) {
    const days = daysParam === undefined || daysParam === '' ? 7 : Number(daysParam);
    if (!Number.isInteger(days) || days < 1 || days > 31) {
      throw new BadRequestException({
        message: 'Số ngày thống kê phải là số nguyên từ 1 đến 31',
        errorCode: 'ERR_INVALID_RANGE',
        field: 'days',
      });
    }
    await this.requireShipper(shipperCode);
    const dayKeys = lastNDaysVn(days);
    const from = startOfVnDay(dayKeys[0]);
    const logs = (await this.logRepo.find({ where: { shipperCode } })).filter(
      (l) => new Date(l.occurredAt).getTime() >= from.getTime(),
    );

    const buckets = new Map(
      dayKeys.map((d) => [
        d,
        { date: d, pickups: 0, delivered: 0, failed: 0, codCollected: 0, earnings: 0, successRate: 0 },
      ]),
    );
    for (const l of logs) {
      const b = buckets.get(vnDateKey(new Date(l.occurredAt)));
      if (!b) continue;
      if (l.action === 'PICKED_UP') b.pickups += 1;
      if (l.action === 'DELIVERED') {
        b.delivered += 1;
        b.codCollected += Number(l.codAmount || 0);
      }
      if (l.action === 'FAILED') b.failed += 1;
      b.earnings += Number(l.earning || 0);
    }
    const daily = [...buckets.values()].map((b) => ({
      ...b,
      successRate: b.delivered + b.failed > 0 ? round2((b.delivered / (b.delivered + b.failed)) * 100) : 0,
    }));
    const totals = daily.reduce(
      (t, b) => ({
        pickups: t.pickups + b.pickups,
        delivered: t.delivered + b.delivered,
        failed: t.failed + b.failed,
        codCollected: t.codCollected + b.codCollected,
        earnings: t.earnings + b.earnings,
      }),
      { pickups: 0, delivered: 0, failed: 0, codCollected: 0, earnings: 0 },
    );
    const attempts = totals.delivered + totals.failed;
    const today = daily[daily.length - 1];
    return {
      shipperCode,
      days,
      from: dayKeys[0],
      to: dayKeys[dayKeys.length - 1],
      earningRules: EARNING_RULES,
      today,
      totals: {
        ...totals,
        successRate: attempts > 0 ? round2((totals.delivered / attempts) * 100) : 0,
        averageEarningPerDay: Math.round(totals.earnings / days),
      },
      daily,
    };
  }

  // -------------------------------------------------------------------------
  // UC31: Shipper gửi vị trí GPS
  // -------------------------------------------------------------------------
  async updateLocation(shipperCode: string, dto: ShipperLocationDto) {
    const shipper = await this.requireShipper(shipperCode);
    if (!shipper.isOnline) {
      throw new BadRequestException({
        message: 'Chỉ ghi nhận vị trí khi tài xế đang ONLINE. Vui lòng bật trạng thái nhận đơn.',
        errorCode: 'ERR_SHIPPER_OFFLINE',
      });
    }
    if (!isInsideVietnam(Number(dto.lat), Number(dto.lng))) {
      throw new BadRequestException({
        message: 'Tọa độ GPS không hợp lệ (nằm ngoài lãnh thổ Việt Nam)',
        errorCode: 'ERR_LOCATION_OUT_OF_RANGE',
        field: 'lat',
      });
    }
    shipper.lastLat = Number(dto.lat);
    shipper.lastLng = Number(dto.lng);
    shipper.locationAccuracyM = dto.accuracy !== undefined ? Math.round(Number(dto.accuracy)) : null;
    shipper.lastLocationAt = new Date();
    const saved = await this.shipperRepo.save(shipper);
    return {
      shipperCode: saved.shipperCode,
      lat: saved.lastLat,
      lng: saved.lastLng,
      accuracy: saved.locationAccuracyM,
      updatedAt: saved.lastLocationAt,
    };
  }

  /**
   * UC31: Vị trí tài xế hiển thị khi khách tra cứu công khai.
   * Chỉ công bố khi đơn đang giao (OUT_FOR_DELIVERY) và vị trí còn mới; tên tài xế được rút gọn.
   */
  async getPublicShipperLocation(trackingCode: string) {
    const order = await this.orderRepo.findOneBy({ trackingCode: trackingCode.trim().toUpperCase() });
    if (!order) {
      throw new NotFoundException({
        message: `Không tìm thấy vận đơn ${trackingCode}`,
        errorCode: 'ERR_ORDER_NOT_FOUND',
      });
    }
    const destination = this.receiverPoint(order);
    const base = {
      trackingCode: order.trackingCode,
      orderStatus: order.orderStatus,
      destination: { ...destination, district: order.receiverDistrict },
    };
    if (order.orderStatus !== WAYBILL_STATUS.OUT_FOR_DELIVERY || !order.assignedShipperCode) {
      return { ...base, available: false, reason: 'Vị trí tài xế chỉ hiển thị khi đơn đang được giao' };
    }
    const shipper = await this.shipperRepo.findOneBy({ shipperCode: order.assignedShipperCode });
    if (!shipper || !this.hasFreshLocation(shipper)) {
      return { ...base, available: false, reason: 'Tài xế chưa chia sẻ vị trí gần đây' };
    }
    const position = { lat: shipper.lastLat!, lng: shipper.lastLng! };
    const road = await fetchRoadRoute([position, destination]);
    return {
      ...base,
      available: true,
      // Không trả tên tài xế: endpoint công khai chỉ cần mã vận đơn, còn tên (kể cả viết tắt) chỉ hiện
      // sau khi người nhận xác minh 4 số cuối SĐT ở Tracking Service.
      position,
      updatedAt: shipper.lastLocationAt,
      distanceKm: round2(road.distanceKm),
      etaMinutes: Math.max(1, Math.round(road.durationMinutes)),
      distanceSource: road.provider,
      routePath: road.geometry,
    };
  }

  // -------------------------------------------------------------------------
  // UC19: Danh sách giao/lấy theo lộ trình tối ưu
  // -------------------------------------------------------------------------
  async getOptimizedRoute(shipperCode: string, type = 'delivery') {
    if (!['delivery', 'pickup'].includes(type)) {
      throw new BadRequestException({
        message: 'Loại lộ trình phải là delivery hoặc pickup',
        errorCode: 'ERR_INVALID_ROUTE_TYPE',
        field: 'type',
      });
    }
    const shipper = await this.requireShipper(shipperCode);
    const status = type === 'pickup' ? WAYBILL_STATUS.WAITING_FOR_PICKUP : WAYBILL_STATUS.OUT_FOR_DELIVERY;
    const orders = await this.orderRepo.find({
      where: { assignedShipperCode: shipperCode, orderStatus: status },
      order: { updatedAt: 'ASC' },
    });

    const hub = await this.hubRepo.findOneBy({ hubCode: shipper.hubCode });
    let origin: GeoPoint & { source: string; label: string };
    if (this.hasFreshLocation(shipper)) {
      origin = { lat: shipper.lastLat!, lng: shipper.lastLng!, source: 'GPS', label: 'Vị trí hiện tại của bạn' };
    } else if (hub) {
      origin = { lat: hub.lat, lng: hub.lng, source: 'HUB', label: `${hub.hubCode} – ${hub.hubName}` };
    } else {
      const c = approximateCoordinates('Quận 1');
      origin = { ...c, source: 'HUB', label: shipper.hubCode };
    }

    // Đơn còn tọa độ xấp xỉ: nhờ Geocoding Service bổ sung chạy nền, lần tải sau sẽ chính xác hơn
    orders.filter(needsEnrichment).forEach((o) => scheduleEnrichment(this.orderRepo, o.trackingCode));

    const points = orders.map((o) => (type === 'pickup' ? this.senderPoint(o) : this.receiverPoint(o)));
    // Chỉ đường bằng địa chỉ dạng chữ: Google Maps tự tìm đúng số nhà kể cả khi tọa độ của mình chỉ là xấp xỉ
    const navTargets = orders.map((o) =>
      type === 'pickup'
        ? navigationAddress(o.senderAddress, o.senderDistrict)
        : navigationAddress(o.receiverAddress, o.receiverDistrict),
    );

    if (orders.length === 0) {
      return {
        type,
        shipperCode,
        origin,
        stops: [],
        routePath: [],
        distanceSource: 'OSRM',
        totalStops: 0,
        atRiskStops: 0,
        totalDistanceKm: 0,
        naiveDistanceKm: 0,
        savedPercent: 0,
        estimatedDurationMinutes: 0,
        totalCodAmount: 0,
        googleMapsUrl: null,
        algorithm: routeAlgorithmName(0),
      };
    }

    // Lấy ma trận khoảng cách & thời gian chạy đường bộ thực tế N x N từ OSRM Table API
    const matrix = await fetchRoadMatrix([origin, ...points]);
    const sequence = type === 'delivery'
      ? optimizeRouteByDeadline(matrix.distancesKm, orders.map((o) => o.estimatedDeliveryTo))
      : optimizeRoute(matrix.distancesKm, points.length);
    const optimizedPoints = sequence.map((i) => points[i]);

    // Lấy tọa độ tuyến đường bộ thực tế bám phố từ OSRM Route API để vẽ lên bản đồ
    const roadRoute = await fetchRoadRoute([origin, ...optimizedPoints]);

    const routeStartedAt = Date.now();
    let cumulative = 0;
    let minutes = 0;
    let prevMatrixIdx = 0;
    const stops = sequence.map((idx, k) => {
      const o = orders[idx];
      const p = points[idx];
      const curMatrixIdx = idx + 1;
      const leg = matrix.distancesKm[prevMatrixIdx][curMatrixIdx];
      const legMin = matrix.durationsMinutes[prevMatrixIdx][curMatrixIdx];
      cumulative += leg;
      minutes += legMin + (k > 0 ? SERVICE_MINUTES_PER_STOP : 0);
      prevMatrixIdx = curMatrixIdx;
      const deadline = type === 'delivery' ? parseEtaDeadline(o.estimatedDeliveryTo) : null;
      const arrival = new Date(routeStartedAt + minutes * 60_000);
      const slack = deadline ? Math.floor((deadline.getTime() - arrival.getTime()) / 60_000) : null;
      return {
        sequence: k + 1,
        trackingCode: o.trackingCode,
        contactName: type === 'pickup' ? o.senderName : o.receiverName,
        contactPhone: type === 'pickup' ? o.senderPhone : o.receiverPhone,
        address: type === 'pickup' ? o.senderAddress : o.receiverAddress,
        district: type === 'pickup' ? o.senderDistrict : o.receiverDistrict,
        lat: p.lat,
        lng: p.lng,
        locationAccuracy: ((type === 'pickup' ? o.senderGeoAccuracy : o.receiverGeoAccuracy) === 'EXACT'
          ? 'EXACT'
          : 'APPROXIMATE') as 'EXACT' | 'APPROXIMATE',
        codAmount: Number(o.codAmount || 0),
        deadlineDate: deadline ? o.estimatedDeliveryTo : null,
        projectedArrivalAt: arrival.toISOString(),
        deadlineSlackMinutes: slack,
        atRisk: slack !== null && slack < 0,
        legDistanceKm: round2(leg),
        cumulativeDistanceKm: round2(cumulative),
        etaMinutes: Math.max(1, Math.round(minutes)),
        navigationUrl: googleMapsPointUrl(navTargets[idx] || p),
      };
    });

    const naiveOrder = orders.map((_, i) => i);
    const optimizedKm = pathLengthKm(matrix.distancesKm, sequence);
    const naiveKm = pathLengthKm(matrix.distancesKm, naiveOrder);
    return {
      type,
      shipperCode,
      origin,
      stops,
      routePath: roadRoute.geometry,
      distanceSource: matrix.provider,
      totalStops: stops.length,
      atRiskStops: stops.filter((stop) => stop.atRisk).length,
      totalDistanceKm: round2(optimizedKm),
      naiveDistanceKm: round2(naiveKm),
      savedPercent: naiveKm > 0 ? round2(((naiveKm - optimizedKm) / naiveKm) * 100) : 0,
      estimatedDurationMinutes: Math.max(1, Math.round(minutes + SERVICE_MINUTES_PER_STOP)),
      totalCodAmount: stops.reduce((s, x) => s + x.codAmount, 0),
      googleMapsUrl: googleMapsDirectionsUrl(
        origin,
        sequence.map((i) => navTargets[i] || points[i]),
      ),
      algorithm: (type === 'delivery' ? 'Ưu tiên hạn giao theo ngày + ' : '') + routeAlgorithmName(stops.length),
    };
  }

  private senderPoint(o: DispatchOrderEntity): GeoPoint {
    return o.senderLat != null && o.senderLng != null
      ? { lat: Number(o.senderLat), lng: Number(o.senderLng) }
      : approximateCoordinates(o.senderDistrict, o.senderAddress);
  }

  private receiverPoint(o: DispatchOrderEntity): GeoPoint {
    return o.receiverLat != null && o.receiverLng != null
      ? { lat: Number(o.receiverLat), lng: Number(o.receiverLng) }
      : approximateCoordinates(o.receiverDistrict, o.receiverAddress);
  }

  private hasFreshLocation(s: ShipperEntity): boolean {
    if (s.lastLat == null || s.lastLng == null || !s.lastLocationAt) return false;
    return Date.now() - new Date(s.lastLocationAt).getTime() <= LOCATION_FRESH_MINUTES * 60 * 1000;
  }

  private async requireShipper(shipperCode: string) {
    const shipper = await this.shipperRepo.findOneBy({ shipperCode });
    if (!shipper) {
      throw new NotFoundException({
        message: `Không tìm thấy hồ sơ tài xế ${shipperCode}`,
        errorCode: 'ERR_SHIPPER_NOT_FOUND',
      });
    }
    return shipper;
  }
}

/** "Nguyễn Văn Tài" -> "Tài xế Tài (N. V.)" – không lộ họ tên đầy đủ trên trang công khai. */
export function maskName(fullName: string): string {
  const parts = (fullName || '').trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'Tài xế SPX';
  const given = parts[parts.length - 1];
  const initials = parts.slice(0, -1).map((p) => `${p[0].toUpperCase()}.`).join(' ');
  return initials ? `${given} (${initials})` : given;
}
