#!/usr/bin/env node
/**
 * Demo các đặc trưng hướng dịch vụ (SOA) của FDeli – chạy sau `docker compose up -d --build`.
 *
 *   node scripts/soa-demo.mjs            # Registry + SOAP + Orchestration/Saga
 *   node scripts/soa-demo.mjs --chaos    # thêm demo Circuit Breaker (tạm dừng container eta-service)
 *
 * Biến môi trường: GATEWAY_URL (mặc định http://localhost:8080), CONSUL_URL (http://localhost:8500),
 * SHOP_USER / SHOP_PASS (mặc định SHOP_01 / 123456).
 */
import { execSync } from 'node:child_process';

const GATEWAY = process.env.GATEWAY_URL || 'http://localhost:8080';
const CONSUL = process.env.CONSUL_URL || 'http://localhost:8500';
const SHOP_USER = process.env.SHOP_USER || 'SHOP_01';
const SHOP_PASS = process.env.SHOP_PASS || '123456';
const SOAP_URL = `${GATEWAY}/ws/partner`;
const NS = 'http://fdeli.vn/ws/partner/v1';
const CHAOS = process.argv.includes('--chaos');

const c = { b: (s) => `\x1b[1m${s}\x1b[0m`, g: (s) => `\x1b[32m${s}\x1b[0m`, r: (s) => `\x1b[31m${s}\x1b[0m`, y: (s) => `\x1b[33m${s}\x1b[0m`, d: (s) => `\x1b[2m${s}\x1b[0m` };
const title = (s) => console.log(`\n${c.b('━━ ' + s + ' ' + '━'.repeat(Math.max(0, 70 - s.length)))}`);
let failures = 0;
const check = (ok, msg) => {
  console.log(`  ${ok ? c.g('✔') : c.r('✘')} ${msg}`);
  if (!ok) failures++;
};

// ----------------------------------------------------------------------------- SOAP helpers
const envelope = (body) =>
  `<?xml version="1.0" encoding="UTF-8"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:p="${NS}">
  <soapenv:Header/>
  <soapenv:Body>${body}</soapenv:Body>
</soapenv:Envelope>`;

async function soap(body) {
  const res = await fetch(SOAP_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'text/xml; charset=utf-8', SOAPAction: '""' },
    body: envelope(body),
  });
  return { status: res.status, xml: await res.text() };
}

const tag = (xml, name) => {
  const m = xml.match(new RegExp(`<(?:\\w+:)?${name}(?:\\s[^>]*)?>([\\s\\S]*?)</(?:\\w+:)?${name}>`));
  return m ? m[1] : null;
};
const tags = (xml, name) => [...xml.matchAll(new RegExp(`<(?:\\w+:)?${name}(?:\\s[^>]*)?>([\\s\\S]*?)</(?:\\w+:)?${name}>`, 'g'))].map((m) => m[1]);

function printSaga(xml) {
  const steps = tags(xml, 'step');
  console.log(`  ${c.d('saga')} ${tag(xml, 'sagaId')} → ${c.b(tag(xml, 'status') ?? '')}`);
  for (const s of steps) {
    const st = tag(s, 'status');
    const color = st === 'DONE' ? c.g : st === 'SKIPPED' ? c.d : st === 'COMPENSATED' ? c.y : c.r;
    console.log(`    ${color(st.padEnd(11))} ${tag(s, 'name').padEnd(24)} ${c.d(tag(s, 'service').padEnd(14))} ${tag(s, 'detail')} ${c.d('(' + tag(s, 'durationMs') + 'ms)')}`);
  }
}

const credentials = (u = SHOP_USER, p = SHOP_PASS) =>
  `<p:credentials><p:username>${u}</p:username><p:password>${p}</p:password></p:credentials>`;

const shipment = (extra = '') => `
<p:CreateShipmentRequest>
  ${credentials()}
  <p:sender><p:address>120 Lê Lợi</p:address><p:district>Quận 1</p:district></p:sender>
  <p:receiver><p:name>Đối Tác SOAP Demo</p:name><p:phone>0909123456</p:phone><p:address>88 Võ Văn Ngân</p:address><p:district>TP. Thủ Đức</p:district></p:receiver>
  <p:parcel><p:itemName>Hộp quà (đơn từ đối tác)</p:itemName><p:weightGram>1200</p:weightGram><p:lengthCm>30</p:lengthCm><p:widthCm>20</p:widthCm><p:heightCm>15</p:heightCm><p:codAmount>150000</p:codAmount></p:parcel>
  ${extra}
</p:CreateShipmentRequest>`;

// ----------------------------------------------------------------------------- 1. Registry
title('1. SERVICE REGISTRY (Consul) – các dịch vụ tự đăng ký & được kiểm tra sức khỏe');
try {
  const services = await (await fetch(`${CONSUL}/v1/catalog/services`)).json();
  const names = Object.keys(services).filter((n) => n !== 'consul').sort();
  for (const n of names) {
    const health = await (await fetch(`${CONSUL}/v1/health/service/${n}`)).json();
    const passing = health.filter((h) => h.Checks.every((k) => k.Status === 'passing')).length;
    const tagsTxt = (services[n] || []).join(', ');
    console.log(`  ${passing > 0 ? c.g('●') : c.r('●')} ${n.padEnd(18)} ${passing}/${health.length} healthy ${c.d(tagsTxt)}`);
  }
  const expected = ['api-gateway', 'user-service', 'order-service', 'dispatch-service', 'tracking-service', 'eta-service', 'partner-service', 'geocoding-service'];
  check(expected.every((n) => names.includes(n)), `Đủ 8 dịch vụ trong registry (${expected.join(', ')})`);
  console.log(c.d(`  Giao diện Consul: ${CONSUL}/ui`));
} catch (e) {
  check(false, `Không đọc được Consul tại ${CONSUL}: ${e.message}`);
}

// ----------------------------------------------------------------------------- 2. WSDL
title('2. SOAP – hợp đồng WSDL sinh từ XSD (contract-first)');
const wsdl = await (await fetch(`${GATEWAY}/ws/partner.wsdl`)).text();
const ops = [...new Set([...wsdl.matchAll(/operation name="(\w+)"/g)].map((m) => m[1]))];
check(ops.length === 4, `WSDL có ${ops.length} operation: ${ops.join(', ')}`);
console.log(c.d(`  ${GATEWAY}/ws/partner.wsdl · endpoint: ${(wsdl.match(/soap:address location="([^"]+)"/) || [])[1]}`));

// ----------------------------------------------------------------------------- 3. Composition
title('3. SOAP CalculateFee – kết hợp Order Service (Java) + ETA Service (Python/ML)');
let r = await soap(`<p:CalculateFeeRequest><p:senderDistrict>Quận 1</p:senderDistrict><p:receiverDistrict>Hoàn Kiếm - Hà Nội</p:receiverDistrict><p:weightGram>1200</p:weightGram><p:lengthCm>30</p:lengthCm><p:widthCm>20</p:widthCm><p:heightCm>15</p:heightCm></p:CalculateFeeRequest>`);
check(r.status === 200 && tag(r.xml, 'shippingFee'), `Cước ${tag(r.xml, 'shippingFee')}đ · ${tag(r.xml, 'distanceKm')} km · ${tag(r.xml, 'routeTypeLabel')} · giao ${tag(r.xml, 'estimatedDeliveryFrom')} → ${tag(r.xml, 'estimatedDeliveryTo')} (${tag(r.xml, 'etaSource')})`);

r = await soap(`<p:CalculateFeeRequest><p:senderDistrict>Quận 1</p:senderDistrict><p:receiverDistrict>Quận 5</p:receiverDistrict><p:weightGram>-1</p:weightGram><p:lengthCm>30</p:lengthCm><p:widthCm>20</p:widthCm><p:heightCm>15</p:heightCm></p:CalculateFeeRequest>`);
check(r.status === 500 && /faultcode>[^<]*Client/.test(r.xml), `Dữ liệu sai XSD (weightGram=-1) → SOAP Fault Client do kiểm tra schema`);

// ----------------------------------------------------------------------------- 4. Saga OK
title('4. ORCHESTRATION – CreateShipment: Partner Service điều phối 5 bước qua 3 dịch vụ');
r = await soap(shipment('<p:prepayOnline>true</p:prepayOnline>'));
const created = tag(r.xml, 'trackingCode');
check(r.status === 200 && created, `Tạo vận đơn ${created} · cước ${tag(r.xml, 'shippingFee')}đ · thanh toán: ${tag(r.xml, 'paymentUrl') ? 'có link' : '—'}`);
printSaga(r.xml);

// ----------------------------------------------------------------------------- 5. Saga compensation
title('5. SAGA BÙ TRỪ – lỗi ở bước ISSUE_LABEL sau khi đã tạo đơn → tự hủy đơn');
r = await soap(shipment('<p:demoFailAtStep>ISSUE_LABEL</p:demoFailAtStep>'));
check(r.status === 500 && /faultcode>[^<]*Server/.test(r.xml), `SOAP Fault Server: ${tag(r.xml, 'faultstring')}`);
printSaga(r.xml);
const orphan = (tags(r.xml, 'detail').find((d) => /Đã tạo vận đơn/.test(d)) || '').match(/FDL\w+/)?.[0];
if (orphan) {
  await new Promise((res) => setTimeout(res, 1500)); // chờ sự kiện hủy lan sang Tracking (choreography)
  const t = await soap(`<p:TrackShipmentRequest><p:trackingCode>${orphan}</p:trackingCode></p:TrackShipmentRequest>`);
  check(tag(t.xml, 'currentStatus') === 'CANCELLED', `Đơn ${orphan} sau bù trừ có trạng thái ${tag(t.xml, 'currentStatus')} (Tracking Service)`);
}

r = await soap(shipment('<p:maxAcceptableFee>1000</p:maxAcceptableFee>'));
check(/faultcode>[^<]*Client/.test(r.xml) && tag(r.xml, 'errorCode') === 'ERR_FEE_EXCEEDS_LIMIT', `Cước vượt mức đối tác chấp nhận → Fault Client, saga ${tag(r.xml, 'status')} (chưa tạo đơn nên không cần bù trừ)`);

// ----------------------------------------------------------------------------- 6. Track + Cancel
title('6. SOAP TrackShipment / CancelShipment');
if (created) {
  r = await soap(`<p:TrackShipmentRequest><p:trackingCode>${created}</p:trackingCode></p:TrackShipmentRequest>`);
  check(r.status === 200, `${created}: ${tag(r.xml, 'currentStatus')} · ${tags(r.xml, 'event').length} sự kiện hành trình`);
  r = await soap(`<p:CancelShipmentRequest>${credentials()}<p:trackingCode>${created}</p:trackingCode><p:reason>Demo SOA</p:reason></p:CancelShipmentRequest>`);
  check(tag(r.xml, 'orderStatus') === 'CANCELLED', `Hủy ${created} → ${tag(r.xml, 'orderStatus')}`);
}
r = await soap(`<p:CancelShipmentRequest>${credentials(SHOP_USER, 'sai-mat-khau')}<p:trackingCode>FDL1</p:trackingCode></p:CancelShipmentRequest>`);
check(/faultcode>[^<]*Client/.test(r.xml), `Sai mật khẩu → SOAP Fault Client (${tag(r.xml, 'errorCode')})`);

// ----------------------------------------------------------------------------- 7. Circuit breaker
if (CHAOS) {
  title('7. CIRCUIT BREAKER – tạm dừng eta-service');
  execSync('docker stop fdeli-eta-service', { stdio: 'ignore' });
  try {
    const t0 = Date.now();
    const res = await fetch(`${GATEWAY}/api/eta/health`);
    const body = await res.json();
    check(res.status === 503 && body?.data?.errorCode === 'ERR_SERVICE_UNAVAILABLE', `Gateway trả fallback 503 sau ${Date.now() - t0}ms: "${body.message}"`);
    r = await soap(`<p:CalculateFeeRequest><p:senderDistrict>Quận 1</p:senderDistrict><p:receiverDistrict>Quận 5</p:receiverDistrict><p:weightGram>500</p:weightGram><p:lengthCm>20</p:lengthCm><p:widthCm>15</p:widthCm><p:heightCm>10</p:heightCm></p:CalculateFeeRequest>`);
    check(r.status === 200 && tag(r.xml, 'etaSource') === 'UNAVAILABLE', `Báo giá SOAP vẫn chạy khi ETA sập (etaSource=${tag(r.xml, 'etaSource')}, cước ${tag(r.xml, 'shippingFee')}đ)`);
  } finally {
    execSync('docker start fdeli-eta-service', { stdio: 'ignore' });
    console.log(c.d('  Đã khởi động lại eta-service; Consul sẽ đánh dấu healthy sau ~10s.'));
  }
}

console.log(`\n${failures === 0 ? c.g(c.b('TẤT CẢ KIỂM TRA ĐẠT')) : c.r(c.b(failures + ' KIỂM TRA THẤT BẠI'))}`);
process.exit(failures === 0 ? 0 : 1);
