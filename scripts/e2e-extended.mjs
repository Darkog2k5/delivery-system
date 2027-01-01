// Kiểm thử end-to-end cho các Use Case mở rộng (ngoài 12 UC MVP), chạy qua API Gateway.
// Cách dùng: node scripts/e2e-extended.mjs            -> chạy tất cả
//            node scripts/e2e-extended.mjs UC10 UC03  -> chỉ chạy các UC được chọn
//            (UC12 gồm UC29, UC13 gồm UC27, UC19 gồm UC31)
import assert from 'node:assert/strict';

const GATEWAY = process.env.API_GATEWAY_URL || 'http://localhost:8080';
const results = [];

async function api(path, { method = 'GET', token, body, headers = {} } = {}) {
  const res = await fetch(`${GATEWAY}${path}`, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const json = await res.json();
  assert.equal(typeof json.status, 'number', `${path}: thiếu trường status chuẩn`);
  assert.ok('data' in json, `${path}: thiếu trường data chuẩn`);
  return { http: res.status, body: json, data: json.data };
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Chờ tới khi điều kiện đúng (đồng bộ bất đồng bộ qua RabbitMQ), tối đa ~5 giây. */
async function eventually(fn, label) {
  let last;
  for (let i = 0; i < 25; i++) {
    try {
      return await fn();
    } catch (err) {
      last = err;
      await sleep(200);
    }
  }
  throw new Error(`${label}: ${last?.message}`);
}

function pass(uc, title, detail) {
  results.push({ uc, title });
  console.log(`PASS [${uc}] ${title} -> ${detail}`);
}

async function login(identifier, password = '123456') {
  const r = await api('/api/auth/login', { method: 'POST', body: { identifier, password } });
  assert.equal(r.http, 200, `Đăng nhập ${identifier}: ${r.body.message}`);
  return r.data.accessToken;
}

async function createOrder(shopToken, overrides = {}) {
  const r = await api('/api/orders', {
    method: 'POST',
    token: shopToken,
    body: {
      senderAddress: '120 Lê Lợi',
      senderDistrict: 'Quận 1',
      receiverName: 'Người Nhận E2E',
      receiverPhone: '0909111222',
      receiverAddress: '88 Võ Văn Ngân',
      receiverDistrict: 'TP. Thủ Đức',
      itemName: 'Kiện hàng E2E mở rộng',
      actualWeightGram: 800,
      lengthCm: 20,
      widthCm: 15,
      heightCm: 10,
      codAmount: 250000,
      ...overrides,
    },
  });
  assert.equal(r.http, 201, `Tạo đơn: ${r.body.message}`);
  // chờ sự kiện order.created tới Miền 2 & Miền 3
  await eventually(async () => {
    const t = await api(`/api/tracking/${r.data.trackingCode}`, { token: shopToken });
    assert.equal(t.http, 200);
  }, 'order.created chưa đồng bộ sang Tracking');
  return r.data;
}

async function assign(adminToken, trackingCode, shipperCode = 'SHIPPER_01') {
  // order.created tới Dispatch qua RabbitMQ (bất đồng bộ) -> chờ nếu Dispatch chưa có vận đơn
  return eventually(async () => {
    const r = await api('/api/dispatch/assign', {
      method: 'POST',
      token: adminToken,
      body: { trackingCode, shipperCode },
    });
    assert.equal(r.http, 200, `Gán đơn: ${r.body.message}`);
    return r.data;
  }, `Gán đơn ${trackingCode}`);
}

// ---------------------------------------------------------------------------
// UC10: Hủy vận đơn
// ---------------------------------------------------------------------------
async function uc10(ctx) {
  const { shop1, shop2, admin, shipper1 } = ctx;

  // 1) Hủy đơn mới tạo (CREATED)
  const o1 = await createOrder(shop1);
  const c1 = await api(`/api/orders/${o1.trackingCode}/cancel`, {
    method: 'POST',
    token: shop1,
    body: { reason: 'Khách đổi ý (E2E)' },
  });
  assert.equal(c1.http, 200, c1.body.message);
  assert.equal(c1.data.orderStatus, 'CANCELLED');
  assert.equal(c1.data.cancelReason, 'Khách đổi ý (E2E)');
  await eventually(async () => {
    const t = await api(`/api/tracking/${o1.trackingCode}`, { token: shop1 });
    assert.equal(t.data.currentStatus, 'CANCELLED');
    assert.equal(t.data.timeline[0].title, 'Đơn hàng đã bị hủy');
  }, 'Tracking chưa nhận order.cancelled');
  await eventually(async () => {
    const d = await api(`/api/dispatch/dashboard?search=${o1.trackingCode}`, { token: admin });
    assert.equal(d.data.orders[0].orderStatus, 'CANCELLED');
  }, 'Dispatch chưa nhận order.cancelled');
  pass('UC10', 'Shop hủy đơn CREATED, đồng bộ 3 miền', `${o1.trackingCode} -> CANCELLED (Order, Dispatch, Tracking)`);

  // 2) Hủy đơn đã gán tài xế: đơn biến mất khỏi danh sách cần lấy của Shipper
  const o2 = await createOrder(shop1);
  await assign(admin, o2.trackingCode, 'SHIPPER_01');
  const before = await api('/api/dispatch/shipper/profile', { token: shipper1 });
  const c2 = await api(`/api/orders/${o2.trackingCode}/cancel`, { method: 'POST', token: shop1, body: {} });
  assert.equal(c2.http, 200, c2.body.message);
  assert.equal(c2.data.cancelReason, 'Shop chủ động hủy đơn');
  await eventually(async () => {
    const list = await api('/api/dispatch/shipper/orders?tab=pickup', { token: shipper1 });
    assert.ok(!list.data.some((o) => o.trackingCode === o2.trackingCode), 'đơn vẫn còn trong tab Cần lấy');
    const after = await api('/api/dispatch/shipper/profile', { token: shipper1 });
    assert.equal(after.data.activeOrdersCount, Math.max(0, before.data.activeOrdersCount - 1));
  }, 'Shipper vẫn còn giữ đơn đã hủy');
  const pickupCancelled = await api(`/api/dispatch/orders/${o2.trackingCode}/pickup`, {
    method: 'POST',
    token: shipper1,
    body: { scannedBarcode: o2.trackingCode },
  });
  assert.equal(pickupCancelled.http, 400);
  pass('UC10', 'Hủy đơn đã gán tài xế', `${o2.trackingCode} thu hồi khỏi SHIPPER_01, quét lấy hàng bị chặn (400)`);

  // 3) Shop khác không được hủy; Shipper bị Gateway chặn
  const o3 = await createOrder(shop1);
  const other = await api(`/api/orders/${o3.trackingCode}/cancel`, { method: 'POST', token: shop2, body: {} });
  assert.equal(other.http, 403);
  assert.equal(other.data.errorCode, 'ERR_NOT_ORDER_OWNER');
  const byShipper = await api(`/api/orders/${o3.trackingCode}/cancel`, { method: 'POST', token: shipper1, body: {} });
  assert.equal(byShipper.http, 403);
  assert.equal(byShipper.data.errorCode, 'ERR_FORBIDDEN');
  pass('UC10', 'Phân quyền hủy đơn', 'Shop khác -> 403 ERR_NOT_ORDER_OWNER; Shipper -> 403 tại Gateway');

  // 4) Không được hủy sau khi đã lấy hàng
  await assign(admin, o3.trackingCode, 'SHIPPER_01');
  const picked = await api(`/api/dispatch/orders/${o3.trackingCode}/pickup`, {
    method: 'POST',
    token: shipper1,
    body: { scannedBarcode: o3.trackingCode },
  });
  assert.equal(picked.http, 200);
  await eventually(async () => {
    const o = await api(`/api/orders/${o3.trackingCode}`, { token: shop1 });
    assert.equal(o.data.orderStatus, 'PICKED_UP');
  }, 'Order Service chưa đồng bộ PICKED_UP');
  const late = await api(`/api/orders/${o3.trackingCode}/cancel`, { method: 'POST', token: shop1, body: {} });
  assert.equal(late.http, 400);
  assert.equal(late.data.errorCode, 'ERR_ORDER_NOT_CANCELLABLE');
  pass('UC10', 'Chặn hủy sau khi lấy hàng', `${o3.trackingCode} PICKED_UP -> 400 ERR_ORDER_NOT_CANCELLABLE`);
}

// ---------------------------------------------------------------------------
// Tiện ích tạo tài khoản mới cho từng lần chạy (để chạy lại nhiều lần không trùng SĐT)
// ---------------------------------------------------------------------------
let phoneSeq = 0;
function freshPhone() {
  phoneSeq += 1;
  return `03${String(Date.now()).slice(-7)}${phoneSeq % 10}`;
}

async function registerUser(role = 'CUSTOMER', password = '123456') {
  const phone = freshPhone();
  const r = await api('/api/auth/register', {
    method: 'POST',
    body: { fullName: `E2E ${role} ${phone}`, phone, password, role, hubCode: role === 'SHIPPER' ? 'HUB-TD' : undefined },
  });
  assert.equal(r.http, 201, `Đăng ký ${role}: ${r.body.message}`);
  return { phone, password, token: r.data.accessToken, user: r.data.user };
}

// ---------------------------------------------------------------------------
// UC03: Quên mật khẩu (OTP)
// ---------------------------------------------------------------------------
async function uc03() {
  const acc = await registerUser();

  const unknown = await api('/api/auth/forgot-password', { method: 'POST', body: { identifier: '0399999999' } });
  assert.equal(unknown.http, 404);
  assert.equal(unknown.data.errorCode, 'ERR_USER_NOT_FOUND');

  const otp = await api('/api/auth/forgot-password', { method: 'POST', body: { identifier: acc.phone } });
  assert.equal(otp.http, 200, otp.body.message);
  assert.match(otp.data.demoOtp, /^\d{6}$/);
  assert.ok(otp.data.maskedPhone.includes('*') && !otp.data.maskedPhone.includes(acc.phone.slice(3, 7)));
  const again = await api('/api/auth/forgot-password', { method: 'POST', body: { identifier: acc.phone } });
  assert.equal(again.http, 429);
  assert.equal(again.data.errorCode, 'ERR_OTP_TOO_FREQUENT');
  pass('UC03', 'Gửi OTP qua Gateway (endpoint công khai)', `SĐT ${otp.data.maskedPhone}, hiệu lực ${otp.data.expiresInSeconds}s; gửi lại ngay -> 429`);

  const wrongCode = otp.data.demoOtp === '000000' ? '111111' : '000000';
  const wrong = await api('/api/auth/reset-password', {
    method: 'POST',
    body: { identifier: acc.phone, otp: wrongCode, newPassword: 'matkhaumoi1' },
  });
  assert.equal(wrong.http, 400);
  assert.equal(wrong.data.errorCode, 'ERR_INVALID_OTP');
  const badFormat = await api('/api/auth/reset-password', {
    method: 'POST',
    body: { identifier: acc.phone, otp: '12ab', newPassword: 'matkhaumoi1' },
  });
  assert.equal(badFormat.http, 400);
  pass('UC03', 'Từ chối OTP sai', `OTP sai -> ERR_INVALID_OTP; sai định dạng -> 400 (${badFormat.data.field || 'validation'})`);

  const ok = await api('/api/auth/reset-password', {
    method: 'POST',
    body: { identifier: acc.phone, otp: otp.data.demoOtp, newPassword: 'matkhaumoi1' },
  });
  assert.equal(ok.http, 200, ok.body.message);
  const oldLogin = await api('/api/auth/login', { method: 'POST', body: { identifier: acc.phone, password: '123456' } });
  assert.equal(oldLogin.http, 401);
  await login(acc.phone, 'matkhaumoi1');
  const reuse = await api('/api/auth/reset-password', {
    method: 'POST',
    body: { identifier: acc.phone, otp: otp.data.demoOtp, newPassword: 'matkhaumoi2' },
  });
  assert.equal(reuse.http, 400);
  pass('UC03', 'Đặt lại mật khẩu bằng OTP', 'mật khẩu cũ -> 401, mật khẩu mới đăng nhập OK, OTP dùng lại -> 400');
}

// ---------------------------------------------------------------------------
// UC04: Quản lý hồ sơ cá nhân
// ---------------------------------------------------------------------------
async function uc04() {
  const acc = await registerUser();

  const me = await api('/api/auth/me', { token: acc.token });
  assert.equal(me.http, 200);
  assert.equal(me.data.userCode, acc.user.userCode);

  const upd = await api('/api/users/me', {
    method: 'PUT',
    token: acc.token,
    body: { fullName: 'Shop Đổi Tên E2E', email: 'shop.e2e@example.com', defaultAddress: '45 Nguyễn Trãi, Quận 5' },
  });
  assert.equal(upd.http, 200, upd.body.message);
  assert.equal(upd.data.user.fullName, 'Shop Đổi Tên E2E');
  assert.ok(upd.data.accessToken, 'phải cấp JWT mới chứa họ tên mới');
  const me2 = await api('/api/auth/me', { token: upd.data.accessToken });
  assert.equal(me2.data.email, 'shop.e2e@example.com');
  const badEmail = await api('/api/users/me', { method: 'PUT', token: acc.token, body: { fullName: 'X Y', email: 'khong-hop-le' } });
  assert.equal(badEmail.http, 400);
  pass('UC04', 'Cập nhật hồ sơ', `${acc.user.userCode}: tên/email/địa chỉ mới, JWT mới; email sai -> 400`);

  const wrongPw = await api('/api/users/me/password', {
    method: 'PUT',
    token: acc.token,
    body: { currentPassword: 'sai-roi', newPassword: 'abc12345' },
  });
  assert.equal(wrongPw.http, 400);
  assert.equal(wrongPw.data.errorCode, 'ERR_WRONG_PASSWORD');
  const changed = await api('/api/users/me/password', {
    method: 'PUT',
    token: acc.token,
    body: { currentPassword: '123456', newPassword: 'abc12345' },
  });
  assert.equal(changed.http, 200, changed.body.message);
  await login(acc.phone, 'abc12345');
  const anon = await api('/api/users/me/password', { method: 'PUT', body: { currentPassword: 'a', newPassword: 'bbbbbb' } });
  assert.equal(anon.http, 401);
  pass('UC04', 'Đổi mật khẩu', 'sai mật khẩu hiện tại -> ERR_WRONG_PASSWORD; đổi OK -> đăng nhập bằng mật khẩu mới; không token -> 401');
}

// ---------------------------------------------------------------------------
// UC05: Sổ địa chỉ
// ---------------------------------------------------------------------------
async function uc05() {
  const acc = await registerUser();
  const other = await registerUser();
  const t = acc.token;
  const mk = (addressType, label, extra = {}) => ({
    addressType,
    label,
    contactName: `Liên hệ ${label}`,
    contactPhone: '0912000111',
    addressLine: `${label} - 10 Lý Tự Trọng`,
    district: addressType === 'PICKUP' ? 'Quận 1' : 'TP. Thủ Đức',
    ...extra,
  });

  const a1 = await api('/api/users/me/addresses', { method: 'POST', token: t, body: mk('PICKUP', 'Kho chính') });
  assert.equal(a1.http, 201, a1.body.message);
  assert.equal(a1.data.isDefault, true);
  const a2 = await api('/api/users/me/addresses', { method: 'POST', token: t, body: mk('PICKUP', 'Kho phụ', { isDefault: true }) });
  const d1 = await api('/api/users/me/addresses', { method: 'POST', token: t, body: mk('DELIVERY', 'Khách quen') });
  const list = await api('/api/users/me/addresses', { token: t });
  assert.equal(list.data.length, 3);
  const pickDefaults = list.data.filter((a) => a.addressType === 'PICKUP' && a.isDefault);
  assert.deepEqual(pickDefaults.map((a) => a.id), [a2.data.id]);
  assert.ok(list.data.find((a) => a.id === d1.data.id).isDefault);
  pass('UC05', 'Thêm địa chỉ & mặc định theo loại', `3 địa chỉ; PICKUP mặc định = "${a2.data.label}", DELIVERY mặc định = "${d1.data.label}"`);

  const bad = await api('/api/users/me/addresses', { method: 'POST', token: t, body: mk('PICKUP', 'Sai SĐT', { contactPhone: '12345' }) });
  assert.equal(bad.http, 400);
  const steal = await api(`/api/users/me/addresses/${a1.data.id}`, { method: 'DELETE', token: other.token });
  assert.equal(steal.http, 404);
  assert.equal(steal.data.errorCode, 'ERR_ADDRESS_NOT_FOUND');
  pass('UC05', 'Kiểm tra dữ liệu & quyền sở hữu', 'SĐT sai -> 400; người khác xóa -> 404 ERR_ADDRESS_NOT_FOUND');

  const upd = await api(`/api/users/me/addresses/${a1.data.id}`, { method: 'PUT', token: t, body: mk('PICKUP', 'Kho chính (mới)') });
  assert.equal(upd.data.label, 'Kho chính (mới)');
  const del = await api(`/api/users/me/addresses/${a2.data.id}`, { method: 'DELETE', token: t });
  assert.equal(del.http, 200);
  const after = await api('/api/users/me/addresses', { token: t });
  assert.ok(after.data.find((a) => a.id === a1.data.id).isDefault, 'xóa địa chỉ mặc định phải đẩy địa chỉ còn lại lên');
  const setDef = await api(`/api/users/me/addresses/${d1.data.id}/default`, { method: 'PATCH', token: t });
  assert.equal(setDef.http, 200);
  pass('UC05', 'Sửa / xóa / đặt mặc định', 'xóa địa chỉ mặc định -> địa chỉ còn lại tự thành mặc định');

  // Dùng địa chỉ từ sổ để tạo đơn
  const pick = after.data.find((a) => a.addressType === 'PICKUP' && a.isDefault);
  const recv = after.data.find((a) => a.addressType === 'DELIVERY' && a.isDefault);
  const order = await createOrder(t, {
    senderName: pick.contactName,
    senderPhone: pick.contactPhone,
    senderAddress: pick.addressLine,
    senderDistrict: pick.district,
    receiverName: recv.contactName,
    receiverPhone: recv.contactPhone,
    receiverAddress: recv.addressLine,
    receiverDistrict: recv.district,
  });
  assert.equal(order.receiverName, recv.contactName);
  pass('UC05', 'Tạo đơn từ sổ địa chỉ', `${order.trackingCode}: ${pick.district} -> ${recv.district}`);
}

// ---------------------------------------------------------------------------
// UC24: Quản trị người dùng (khóa/mở khóa, duyệt tài xế)
// ---------------------------------------------------------------------------
async function uc24(ctx) {
  const { admin, shop1 } = ctx;

  const listed = await api('/api/users?role=CUSTOMER&status=ACTIVE&keyword=SHOP_0', { token: admin });
  assert.equal(listed.http, 200);
  assert.ok(listed.data.length >= 5 && listed.data.every((u) => u.role === 'ROLE_CUSTOMER'));
  const byShop = await api('/api/users', { token: shop1 });
  assert.equal(byShop.http, 403);
  pass('UC24', 'Tra cứu người dùng (Admin)', `lọc Shop đang hoạt động: ${listed.data.length} tài khoản; Shop gọi -> 403`);

  // Khóa tài khoản đang đăng nhập -> token cũ bị chặn ngay tại Gateway
  const victim = await registerUser();
  const okBefore = await api('/api/orders/my', { token: victim.token });
  assert.equal(okBefore.http, 200);
  const shopTryLock = await api(`/api/users/${victim.user.userCode}/status`, {
    method: 'PATCH',
    token: shop1,
    body: { active: false },
  });
  assert.equal(shopTryLock.http, 403);
  const lock = await api(`/api/users/${victim.user.userCode}/status`, {
    method: 'PATCH',
    token: admin,
    body: { active: false, reason: 'Gửi hàng cấm (E2E)' },
  });
  assert.equal(lock.http, 200, lock.body.message);
  assert.equal(lock.data.active, false);
  const blocked = await api('/api/orders/my', { token: victim.token });
  assert.equal(blocked.http, 403);
  assert.equal(blocked.data.errorCode, 'ERR_ACCOUNT_LOCKED');
  const relogin = await api('/api/auth/login', { method: 'POST', body: { identifier: victim.phone, password: '123456' } });
  assert.equal(relogin.http, 403);
  assert.equal(relogin.data.errorCode, 'ERR_ACCOUNT_LOCKED');
  assert.ok(relogin.body.message.includes('Gửi hàng cấm (E2E)'));
  pass('UC24', 'Khóa tài khoản', `${victim.user.userCode}: JWT đang dùng -> 403 tại Gateway, đăng nhập lại -> 403 kèm lý do`);

  const unlock = await api(`/api/users/${victim.user.userCode}/status`, { method: 'PATCH', token: admin, body: { active: true } });
  assert.equal(unlock.http, 200);
  const okAgain = await api('/api/orders/my', { token: victim.token });
  assert.equal(okAgain.http, 200);
  const selfLock = await api('/api/users/ADMIN_01/status', { method: 'PATCH', token: admin, body: { active: false } });
  assert.equal(selfLock.data.errorCode, 'ERR_CANNOT_LOCK_SELF');
  pass('UC24', 'Mở khóa & ràng buộc', 'mở khóa -> token dùng lại được ngay; Admin tự khóa mình -> ERR_CANNOT_LOCK_SELF');

  // Shipper mới đăng ký phải chờ duyệt
  const ship = await registerUser('SHIPPER');
  assert.equal(ship.token, null);
  assert.equal(ship.user.approvalStatus, 'PENDING');
  const pendingLogin = await api('/api/auth/login', { method: 'POST', body: { identifier: ship.phone, password: '123456' } });
  assert.equal(pendingLogin.http, 403);
  assert.equal(pendingLogin.data.errorCode, 'ERR_SHIPPER_PENDING_APPROVAL');
  const pending = await api('/api/users?role=SHIPPER&status=PENDING', { token: admin });
  assert.ok(pending.data.some((u) => u.userCode === ship.user.userCode));
  pass('UC24', 'Shipper đăng ký chờ duyệt', `${ship.user.userCode}: không cấp token, đăng nhập -> 403 ERR_SHIPPER_PENDING_APPROVAL`);

  const reject = await api(`/api/users/${ship.user.userCode}/approval`, {
    method: 'PATCH',
    token: admin,
    body: { approved: false, note: 'Thiếu ảnh GPLX' },
  });
  assert.equal(reject.data.approvalStatus, 'REJECTED');
  const rejectedLogin = await api('/api/auth/login', { method: 'POST', body: { identifier: ship.phone, password: '123456' } });
  assert.equal(rejectedLogin.data.errorCode, 'ERR_SHIPPER_REJECTED');
  const approve = await api(`/api/users/${ship.user.userCode}/approval`, {
    method: 'PATCH',
    token: admin,
    body: { approved: true, note: 'Đã bổ sung hồ sơ', hubCode: 'HUB-BT' },
  });
  assert.equal(approve.data.approvalStatus, 'APPROVED');
  assert.equal(approve.data.hubCode, 'HUB-BT');
  const shipLogin = await api('/api/auth/login', { method: 'POST', body: { identifier: ship.phone, password: '123456' } });
  assert.equal(shipLogin.http, 200);
  assert.equal(shipLogin.data.user.hubCode, 'HUB-BT');
  const notShipper = await api('/api/users/SHOP_01/approval', { method: 'PATCH', token: admin, body: { approved: true } });
  assert.equal(notShipper.data.errorCode, 'ERR_NOT_SHIPPER');
  pass('UC24', 'Duyệt / từ chối hồ sơ tài xế', `${ship.user.userCode}: từ chối -> ERR_SHIPPER_REJECTED; duyệt về HUB-BT -> đăng nhập OK`);

  const internal = await api(`/api/users/internal/${ship.user.userCode}/access`);
  assert.equal(internal.http, 403);
  assert.equal(internal.data.errorCode, 'ERR_INTERNAL_ROUTE_FORBIDDEN');
  pass('UC24', 'Endpoint nội bộ được bảo vệ', '/api/users/internal/** từ bên ngoài -> 403');
}

// ===========================================================================
// CÁC USE CASE BỔ SUNG (UC07, UC12–15, UC19, UC22–23, UC25, UC27–33)
// ===========================================================================
const rand = () => Math.random().toString(36).slice(2, 6).toUpperCase();

/** Shipper mới: đăng ký -> Admin duyệt (đồng bộ sang Dispatch) -> đăng nhập -> bật ONLINE. */
async function newShipper(ctx, hubCode = 'HUB-TD') {
  const reg = await registerUser('SHIPPER');
  const code = reg.user.userCode;
  const approve = await api(`/api/users/${code}/approval`, {
    method: 'PATCH',
    token: ctx.admin,
    body: { approved: true, note: 'E2E', hubCode },
  });
  assert.equal(approve.http, 200, approve.body.message);
  const token = await login(reg.phone);
  const online = await api('/api/dispatch/shipper/status', { method: 'PATCH', token, body: { isOnline: true } });
  assert.equal(online.http, 200, online.body.message);
  return { code, token, phone: reg.phone, fullName: reg.user.fullName };
}

async function newShop() {
  const acc = await registerUser('CUSTOMER');
  const token = await login(acc.phone);
  return { ...acc, token, code: acc.user.userCode };
}

/** Đưa đơn qua toàn bộ vòng đời tới OUT_FOR_DELIVERY (và DELIVERED nếu deliver=true). */
async function runToDelivery(shipperToken, trackingCode, { deliver = true, deliverBody = {} } = {}) {
  const steps = [
    [`/api/dispatch/orders/${trackingCode}/pickup`, { scannedBarcode: trackingCode }],
    [`/api/dispatch/orders/${trackingCode}/transit`, { targetStatus: 'IN_TRANSIT' }],
    [`/api/dispatch/orders/${trackingCode}/transit`, { targetStatus: 'OUT_FOR_DELIVERY' }],
  ];
  if (deliver) steps.push([`/api/dispatch/orders/${trackingCode}/deliver`, { codCollected: true, ...deliverBody }]);
  let last;
  for (const [path, body] of steps) {
    last = await api(path, { method: 'POST', token: shipperToken, body });
    assert.equal(last.http, 200, `${path}: ${last.body.message}`);
  }
  return last.data;
}

async function orderOf(shopToken, trackingCode) {
  const my = await api('/api/orders/my', { token: shopToken });
  return my.data.find((o) => o.trackingCode === trackingCode);
}

async function waitOrder(shopToken, trackingCode, predicate, label) {
  return eventually(async () => {
    const o = await orderOf(shopToken, trackingCode);
    assert.ok(o && predicate(o), `${label} (hiện tại: ${o ? `${o.orderStatus}/${o.codStatus}` : 'không thấy'})`);
    return o;
  }, label);
}

async function waitLong(fn, label, timeoutMs = 45000) {
  const start = Date.now();
  let last;
  while (Date.now() - start < timeoutMs) {
    try {
      return await fn();
    } catch (err) {
      last = err;
      await sleep(1000);
    }
  }
  throw new Error(`${label}: ${last?.message}`);
}

// ---------------------------------------------------------------------------
// UC25: Quản lý bưu cục & điều chuyển tài xế
// ---------------------------------------------------------------------------
async function uc25(ctx) {
  const { admin, shop1 } = ctx;
  const hubCode = `HUB-E${rand()}`;
  const body = { hubCode, hubName: 'Bưu cục E2E', district: 'Quận 3', address: '12 Võ Văn Tần', lat: 10.7795, lng: 106.6905 };
  const created = await api('/api/dispatch/hubs', { method: 'POST', token: admin, body });
  assert.equal(created.http, 201, created.body.message);
  const dup = await api('/api/dispatch/hubs', { method: 'POST', token: admin, body });
  assert.equal(dup.http, 409);
  assert.equal(dup.data.errorCode, 'ERR_HUB_EXISTS');
  const badCode = await api('/api/dispatch/hubs', { method: 'POST', token: admin, body: { ...body, hubCode: 'Q3' } });
  assert.equal(badCode.http, 400);
  const badLat = await api('/api/dispatch/hubs', { method: 'POST', token: admin, body: { ...body, hubCode: `HUB-F${rand()}`, lat: 48.8 } });
  assert.equal(badLat.http, 400);
  const byShop = await api('/api/dispatch/hubs', { method: 'POST', token: shop1, body });
  assert.equal(byShop.http, 403);
  const updated = await api(`/api/dispatch/hubs/${hubCode}`, { method: 'PUT', token: admin, body: { ...body, hubName: 'Bưu cục E2E (đổi tên)' } });
  assert.equal(updated.http, 200, updated.body.message);
  assert.equal(updated.data.hubName, 'Bưu cục E2E (đổi tên)');
  pass('UC25', 'Thêm/sửa bưu cục + ràng buộc', `${hubCode}: trùng -> 409, mã sai/tọa độ ngoài VN -> 400, Shop -> 403`);

  // Shipper được duyệt về bưu cục mới -> đồng bộ sang Dispatch (User Service -> Dispatch internal)
  const ship = await newShipper(ctx, hubCode);
  const hubs = await eventually(async () => {
    const h = await api('/api/dispatch/hubs', { token: admin });
    const mine = h.data.find((x) => x.hubCode === hubCode);
    assert.equal(mine.shipperCount, 1);
    return h;
  }, 'Shipper chưa đồng bộ về bưu cục mới');
  const o = await createOrder(shop1);
  await assign(admin, o.trackingCode, ship.code);
  const inUse = await api(`/api/dispatch/hubs/${hubCode}`, { method: 'DELETE', token: admin });
  assert.equal(inUse.http, 409);
  assert.equal(inUse.data.errorCode, 'ERR_HUB_IN_USE');
  const busy = await api(`/api/dispatch/shippers/${ship.code}`, { method: 'PATCH', token: admin, body: { hubCode: 'HUB-Q1' } });
  assert.equal(busy.data.errorCode, 'ERR_SHIPPER_BUSY');
  const spare = await createOrder(shop1);
  // order.created tới Dispatch (MySQL) có thể chậm hơn Tracking vài chục ms -> chờ Dispatch nhận đơn
  await eventually(async () => {
    const badAssign = await api('/api/dispatch/assign', { method: 'POST', token: admin, body: { trackingCode: spare.trackingCode, shipperCode: ship.code, hubCode: 'HUB-NOPE' } });
    assert.equal(badAssign.data.errorCode, 'ERR_HUB_NOT_FOUND');
  }, 'Gán vào bưu cục không tồn tại');
  pass('UC25', 'Thống kê & chặn xóa khi đang dùng', `${hubs.data.length} bưu cục; ${hubCode} có tài xế ${ship.code} + đơn -> xóa 409 ERR_HUB_IN_USE, điều chuyển -> ERR_SHIPPER_BUSY`);

  await api(`/api/orders/${o.trackingCode}/cancel`, { method: 'POST', token: shop1, body: { reason: 'Dọn dữ liệu E2E' } });
  await eventually(async () => {
    const t = await api(`/api/dispatch/shippers/${ship.code}`, { method: 'PATCH', token: admin, body: { hubCode: 'HUB-Q1', vehiclePlate: '59X1-123.45' } });
    assert.equal(t.http, 200, t.body.message);
    assert.equal(t.data.hubCode, 'HUB-Q1');
  }, 'Không điều chuyển được tài xế sau khi hủy đơn');
  const del = await api(`/api/dispatch/hubs/${hubCode}`, { method: 'DELETE', token: admin });
  assert.equal(del.http, 200, del.body.message);
  pass('UC25', 'Điều chuyển tài xế & xóa bưu cục', `${ship.code} -> HUB-Q1 (biển số 59X1-123.45), xóa ${hubCode} -> 200`);
}

// ---------------------------------------------------------------------------
// UC15: Thông báo in-app (chưa đọc / đã đọc) cho Shop và Shipper
// ---------------------------------------------------------------------------
async function uc15(ctx) {
  const { admin, shop1 } = ctx;
  const shop = await newShop();
  const ship = await newShipper(ctx);
  const o = await createOrder(shop.token);
  await assign(admin, o.trackingCode, ship.code);

  const shopCount = await eventually(async () => {
    const c = await api('/api/notifications/my/unread-count', { token: shop.token });
    assert.ok(c.data.unread >= 2, `unread=${c.data.unread}`);
    return c.data.unread;
  }, 'Shop chưa nhận đủ thông báo');
  const shipperNotes = await eventually(async () => {
    const l = await api('/api/notifications/my', { token: ship.token });
    const n = l.data.find((x) => x.trackingCode === o.trackingCode && x.category === 'SHIPPER_TASK');
    assert.ok(n, 'chưa có thông báo giao việc');
    return l.data;
  }, 'Shipper chưa nhận thông báo đơn mới');
  pass('UC15', 'Thông báo cho Shop & Shipper', `${shop.code}: ${shopCount} chưa đọc; ${ship.code}: "${shipperNotes[0].title}"`);

  const list = await api('/api/notifications/my', { token: shop.token });
  const first = list.data[0];
  const foreign = await api(`/api/notifications/${first.notificationId}/read`, { method: 'PATCH', token: shop1 });
  assert.equal(foreign.http, 403);
  assert.equal(foreign.data.errorCode, 'ERR_NOT_NOTIFICATION_OWNER');
  const missing = await api('/api/notifications/khong-ton-tai/read', { method: 'PATCH', token: shop.token });
  assert.equal(missing.http, 404);
  const read = await api(`/api/notifications/${first.notificationId}/read`, { method: 'PATCH', token: shop.token });
  assert.equal(read.http, 200);
  assert.equal(read.data.isRead, true);
  const after = await api('/api/notifications/my/unread-count', { token: shop.token });
  assert.equal(after.data.unread, shopCount - 1);
  pass('UC15', 'Đánh dấu đã đọc', `unread ${shopCount} -> ${after.data.unread}; đọc thông báo người khác -> 403, không tồn tại -> 404`);

  const all = await api('/api/notifications/my/read-all', { method: 'PATCH', token: shop.token });
  assert.equal(all.data.updated, shopCount - 1);
  const zero = await api('/api/notifications/my/unread-count', { token: shop.token });
  assert.equal(zero.data.unread, 0);
  const anon = await api('/api/notifications/my/unread-count');
  assert.equal(anon.http, 401);
  pass('UC15', 'Đọc tất cả & bảo vệ', `read-all cập nhật ${all.data.updated} -> unread 0; không token -> 401`);
}

// ---------------------------------------------------------------------------
// UC14: Đánh giá tài xế
// ---------------------------------------------------------------------------
async function uc14(ctx) {
  const { admin, shop2 } = ctx;
  const shop = await newShop();
  const ship = await newShipper(ctx);
  const o = await createOrder(shop.token);
  const pending = await createOrder(shop.token);
  await assign(admin, o.trackingCode, ship.code);
  await runToDelivery(ship.token, o.trackingCode);
  await waitOrder(shop.token, o.trackingCode, (x) => x.orderStatus === 'DELIVERED' && x.assignedShipperCode === ship.code, 'Order Service chưa nhận DELIVERED');

  const early = await api(`/api/orders/${pending.trackingCode}/rating`, { method: 'POST', token: shop.token, body: { stars: 5 } });
  assert.equal(early.data.errorCode, 'ERR_ORDER_NOT_DELIVERED');
  const invalid = await api(`/api/orders/${o.trackingCode}/rating`, { method: 'POST', token: shop.token, body: { stars: 6 } });
  assert.equal(invalid.http, 400);
  const foreign = await api(`/api/orders/${o.trackingCode}/rating`, { method: 'POST', token: shop2, body: { stars: 5 } });
  assert.equal(foreign.http, 403);
  const rated = await api(`/api/orders/${o.trackingCode}/rating`, { method: 'POST', token: shop.token, body: { stars: 2, comment: 'Giao trễ, thái độ chưa tốt (E2E)' } });
  assert.equal(rated.http, 200, rated.body.message);
  const again = await api(`/api/orders/${o.trackingCode}/rating`, { method: 'POST', token: shop.token, body: { stars: 4 } });
  assert.equal(again.http, 409);
  assert.equal(again.data.errorCode, 'ERR_ALREADY_RATED');
  pass('UC14', 'Shop đánh giá tài xế sau khi giao', `${o.trackingCode} -> 2★; chưa giao -> ERR_ORDER_NOT_DELIVERED, 6★ -> 400, shop khác -> 403, lần 2 -> 409`);

  const summary = await api('/api/orders/ratings/shippers', { token: admin });
  const mine = summary.data.find((s) => s.shipperCode === ship.code);
  assert.equal(mine.ratingCount, 1);
  assert.equal(mine.averageStars, 2);
  const byShop = await api('/api/orders/ratings/shippers', { token: shop.token });
  assert.equal(byShop.http, 403);
  await eventually(async () => {
    const n = await api('/api/notifications/my', { token: admin });
    assert.ok(n.data.some((x) => x.trackingCode === o.trackingCode), 'Admin chưa nhận cảnh báo đánh giá thấp');
  }, 'Cảnh báo đánh giá thấp');
  const myOrder = await orderOf(shop.token, o.trackingCode);
  assert.equal(myOrder.ratingStars, 2);
  pass('UC14', 'Thống kê đánh giá & cảnh báo', `${ship.code}: TB ${mine.averageStars}★/${mine.ratingCount} lượt; ≤2★ -> thông báo ADMIN_01`);
}

// ---------------------------------------------------------------------------
// UC13 + UC27: Khiếu nại & bồi thường
// ---------------------------------------------------------------------------
async function uc13(ctx) {
  const { admin } = ctx;
  const shop = await newShop();
  const email = `shop.${shop.phone}@e2e.spx.vn`;
  const prof = await api('/api/users/me', { method: 'PUT', token: shop.token, body: { fullName: shop.user.fullName, email } });
  assert.equal(prof.http, 200, prof.body.message);
  const ship = await newShipper(ctx);
  const o = await createOrder(shop.token, { codAmount: 200000 });
  const o2 = await createOrder(shop.token, { codAmount: 0 });
  const fresh = await createOrder(shop.token);
  for (const x of [o, o2]) {
    await assign(admin, x.trackingCode, ship.code);
    await runToDelivery(ship.token, x.trackingCode);
  }
  await waitOrder(shop.token, o2.trackingCode, (x) => x.orderStatus === 'DELIVERED', 'Order Service chưa nhận DELIVERED');

  const notAllowed = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: fresh.trackingCode, complaintType: 'LATE', description: 'Đơn chưa được lấy hàng mà đã trễ' } });
  assert.equal(notAllowed.data.errorCode, 'ERR_COMPLAINT_NOT_ALLOWED');
  const cap = 200000 + o.shippingFee;
  const tooMuch = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: o.trackingCode, complaintType: 'DAMAGED', description: 'Hàng bị móp méo khi nhận', requestedAmount: cap + 1000 } });
  assert.equal(tooMuch.data.errorCode, 'ERR_COMPENSATION_EXCEEDS_LIMIT');
  const shortDesc = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: o.trackingCode, complaintType: 'DAMAGED', description: 'ngắn' } });
  assert.equal(shortDesc.http, 400);
  const c = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: o.trackingCode, complaintType: 'DAMAGED', description: 'Hộp bị móp, sản phẩm trầy xước (E2E)', requestedAmount: 80000 } });
  assert.equal(c.http, 201, c.body.message);
  assert.match(c.data.complaintCode, /^KN\d{12}$/);
  assert.equal(c.data.maxCompensation, cap);
  const dup = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: o.trackingCode, complaintType: 'LATE', description: 'Khiếu nại thêm lần nữa' } });
  assert.equal(dup.data.errorCode, 'ERR_COMPLAINT_ALREADY_OPEN');
  pass('UC13', 'Shop gửi khiếu nại', `${c.data.complaintCode} (DAMAGED, yêu cầu 80.000đ, hạn mức ${cap}đ); đơn mới tạo -> NOT_ALLOWED, vượt hạn mức/trùng -> lỗi`);

  const byShop = await api('/api/orders/complaints', { token: shop.token });
  assert.equal(byShop.http, 403);
  const review = await api(`/api/orders/complaints/${c.data.complaintCode}/review`, { method: 'PATCH', token: admin });
  assert.equal(review.data.status, 'IN_REVIEW');
  const review2 = await api(`/api/orders/complaints/${c.data.complaintCode}/review`, { method: 'PATCH', token: admin });
  assert.equal(review2.data.errorCode, 'ERR_COMPLAINT_INVALID_STATE');
  const over = await api(`/api/orders/complaints/${c.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: true, compensationAmount: cap + 1 } });
  assert.equal(over.data.errorCode, 'ERR_COMPENSATION_EXCEEDS_LIMIT');
  const ok = await api(`/api/orders/complaints/${c.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: true, compensationAmount: 60000, note: 'Bồi thường 75% theo biên bản' } });
  assert.equal(ok.http, 200, ok.body.message);
  assert.equal(ok.data.status, 'RESOLVED_COMPENSATED');
  const twice = await api(`/api/orders/complaints/${c.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: false, note: 'x' } });
  assert.equal(twice.data.errorCode, 'ERR_COMPLAINT_ALREADY_RESOLVED');
  pass('UC27', 'Admin tiếp nhận & duyệt bồi thường', `${c.data.complaintCode}: OPEN -> IN_REVIEW -> RESOLVED_COMPENSATED 60.000đ; vượt hạn mức / xử lý lại -> lỗi`);

  const c2 = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: o2.trackingCode, complaintType: 'LATE', description: 'Giao chậm hơn cam kết 2 ngày' } });
  assert.equal(c2.http, 201, c2.body.message);
  const noReason = await api(`/api/orders/complaints/${c2.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: false } });
  assert.equal(noReason.data.errorCode, 'ERR_REJECT_REASON_REQUIRED');
  const rej = await api(`/api/orders/complaints/${c2.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: false, note: 'Giao đúng hạn theo nhật ký hành trình' } });
  assert.equal(rej.data.status, 'RESOLVED_REJECTED');
  const mine = await api('/api/orders/complaints/my', { token: shop.token });
  assert.equal(mine.data.length, 2);
  await eventually(async () => {
    const n = await api('/api/notifications/my', { token: shop.token });
    assert.ok(n.data.filter((x) => x.category === 'COMPLAINT').length >= 2, 'chưa đủ thông báo khiếu nại');
    const box = await api(`/api/notifications/outbox?channel=EMAIL&trackingCode=${o.trackingCode}`, { token: admin });
    const mail = box.data.items.find((m) => m.recipient === email);
    assert.ok(mail && mail.status === 'SENT', 'email kết quả khiếu nại chưa gửi');
  }, 'Thông báo kết quả khiếu nại');
  pass('UC27', 'Từ chối khiếu nại & thông báo', `${c2.data.complaintCode}: thiếu lý do -> lỗi, có lý do -> RESOLVED_REJECTED; Shop nhận in-app + email ${email}`);
}


// ---------------------------------------------------------------------------
// UC22: Shipper nộp tiền COD, bưu cục xác nhận
// ---------------------------------------------------------------------------
async function uc22(ctx) {
  const { admin, shop1 } = ctx;
  const ship = await newShipper(ctx);
  const a = await createOrder(shop1, { codAmount: 150000 });
  const b = await createOrder(shop1, { codAmount: 230000 });
  for (const x of [a, b]) {
    await assign(admin, x.trackingCode, ship.code);
    await runToDelivery(ship.token, x.trackingCode);
  }
  const ov = await api('/api/dispatch/shipper/cod', { token: ship.token });
  assert.equal(ov.data.pendingAmount, 380000);
  assert.equal(ov.data.pendingOrders.length, 2);
  const r = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: { note: 'Nộp cuối ca (E2E)' } });
  assert.equal(r.http, 201, r.body.message);
  assert.match(r.data.remittanceCode, /^COD\d{8}-\d{3}$/);
  assert.equal(r.data.amount, 380000);
  const again = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: {} });
  assert.equal(again.http, 409);
  assert.equal(again.data.errorCode, 'ERR_REMITTANCE_PENDING');
  pass('UC22', 'Shipper lập phiếu nộp COD', `${r.data.remittanceCode}: 380.000đ / 2 đơn; nộp trùng khi đang chờ -> 409`);

  const byShop = await api('/api/dispatch/cod/remittances', { token: shop1 });
  assert.equal(byShop.http, 403);
  const list = await api('/api/dispatch/cod/remittances?status=SUBMITTED', { token: admin });
  assert.ok(list.data.remittances.some((x) => x.remittanceCode === r.data.remittanceCode));
  const wrong = await api(`/api/dispatch/cod/remittances/${r.data.remittanceCode}/confirm`, { method: 'PATCH', token: admin, body: { receivedAmount: 370000 } });
  assert.equal(wrong.data.errorCode, 'ERR_COD_AMOUNT_MISMATCH');
  const ok = await api(`/api/dispatch/cod/remittances/${r.data.remittanceCode}/confirm`, { method: 'PATCH', token: admin, body: { receivedAmount: 380000, note: 'Đủ tiền' } });
  assert.equal(ok.http, 200, ok.body.message);
  assert.equal(ok.data.status, 'CONFIRMED');
  const twice = await api(`/api/dispatch/cod/remittances/${r.data.remittanceCode}/confirm`, { method: 'PATCH', token: admin, body: { receivedAmount: 380000 } });
  assert.equal(twice.data.errorCode, 'ERR_REMITTANCE_ALREADY_REVIEWED');
  const prof = await api('/api/dispatch/shipper/profile', { token: ship.token });
  assert.equal(Number(prof.data.codHolding), 0);
  await waitOrder(shop1, a.trackingCode, (x) => x.codStatus === 'REMITTED', 'Order Service chưa nhận dispatch.cod.remitted');
  await waitOrder(shop1, b.trackingCode, (x) => x.codStatus === 'REMITTED', 'Order Service chưa nhận dispatch.cod.remitted');
  pass('UC22', 'Bưu cục xác nhận tiền', 'lệch tiền -> ERR_COD_AMOUNT_MISMATCH; khớp -> CONFIRMED, codHolding=0, Order Service: 2 đơn REMITTED (RabbitMQ)');

  const c = await createOrder(shop1, { codAmount: 99000 });
  await assign(admin, c.trackingCode, ship.code);
  await runToDelivery(ship.token, c.trackingCode);
  const r2 = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: {} });
  const noNote = await api(`/api/dispatch/cod/remittances/${r2.data.remittanceCode}/reject`, { method: 'PATCH', token: admin, body: {} });
  assert.equal(noNote.http, 400);
  const rej = await api(`/api/dispatch/cod/remittances/${r2.data.remittanceCode}/reject`, { method: 'PATCH', token: admin, body: { note: 'Thiếu 1 tờ 50.000đ, nộp lại' } });
  assert.equal(rej.data.status, 'REJECTED');
  const ov2 = await api('/api/dispatch/shipper/cod', { token: ship.token });
  assert.equal(ov2.data.pendingAmount, 99000);
  assert.equal(ov2.data.activeRemittance, null);
  const r3 = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: {} });
  assert.equal(r3.http, 201);
  await api(`/api/dispatch/cod/remittances/${r3.data.remittanceCode}/confirm`, { method: 'PATCH', token: admin, body: { receivedAmount: 99000 } });
  const none = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: {} });
  assert.equal(none.data.errorCode, 'ERR_NO_COD_TO_REMIT');
  await eventually(async () => {
    const n = await api('/api/notifications/my', { token: ship.token });
    assert.ok(n.data.some((x) => x.message.includes(r.data.remittanceCode) || x.title.includes(r.data.remittanceCode)));
  }, 'Shipper chưa nhận thông báo xác nhận nộp tiền');
  pass('UC22', 'Từ chối phiếu & nộp lại', `${r2.data.remittanceCode} REJECTED -> đơn trở lại chờ nộp -> ${r3.data.remittanceCode} CONFIRMED; hết tiền -> ERR_NO_COD_TO_REMIT`);
}

// ---------------------------------------------------------------------------
// UC12 + UC29: Dòng tiền COD của Shop & đối soát
// ---------------------------------------------------------------------------
async function uc12(ctx) {
  const { admin } = ctx;
  const shop = await newShop();
  const ship = await newShipper(ctx);
  const a = await createOrder(shop.token, { codAmount: 300000 });
  const b = await createOrder(shop.token, { codAmount: 0 });
  for (const x of [a, b]) {
    await assign(admin, x.trackingCode, ship.code);
    await runToDelivery(ship.token, x.trackingCode);
  }
  await waitOrder(shop.token, a.trackingCode, (x) => x.codStatus === 'COLLECTED', 'Order chưa chuyển COLLECTED');
  await waitOrder(shop.token, b.trackingCode, (x) => x.orderStatus === 'DELIVERED', 'Order chưa DELIVERED');
  const s1 = await api('/api/orders/cod/summary', { token: shop.token });
  assert.equal(s1.data.collectedAmount, 300000);
  assert.equal(s1.data.readyOrderCount, 1, 'đơn không COD đã sẵn sàng đối soát');

  const comp = await api('/api/orders/complaints', { method: 'POST', token: shop.token, body: { trackingCode: a.trackingCode, complaintType: 'DAMAGED', description: 'Vỡ một góc sản phẩm khi nhận' } });
  assert.equal(comp.http, 201, comp.body.message);
  const resolved = await api(`/api/orders/complaints/${comp.data.complaintCode}/resolve`, { method: 'PATCH', token: admin, body: { approved: true, compensationAmount: 20000, note: 'Bồi thường E2E' } });
  assert.equal(resolved.http, 200, resolved.body.message);

  const rem = await api('/api/dispatch/shipper/cod/remit', { method: 'POST', token: ship.token, body: {} });
  await api(`/api/dispatch/cod/remittances/${rem.data.remittanceCode}/confirm`, { method: 'PATCH', token: admin, body: { receivedAmount: 300000 } });
  await waitOrder(shop.token, a.trackingCode, (x) => x.codStatus === 'REMITTED', 'Order chưa REMITTED');
  const s2 = await api('/api/orders/cod/summary', { token: shop.token });
  const expected = 300000 - a.shippingFee - b.shippingFee + 20000;
  assert.equal(s2.data.remittedAmount, 300000);
  assert.equal(s2.data.readyOrderCount, 2);
  assert.equal(s2.data.pendingCompensation, 20000);
  assert.equal(s2.data.estimatedNextPayout, expected);
  pass('UC12', 'Theo dõi dòng tiền COD', `COLLECTED 300.000đ -> REMITTED; dự kiến nhận ${expected}đ = COD - cước (${a.shippingFee}+${b.shippingFee}) + bồi thường 20.000đ`);

  const byShop = await api('/api/orders/settlements/run', { method: 'POST', token: shop.token });
  assert.equal(byShop.http, 403);
  const run = await api(`/api/orders/settlements/run?customerCode=${shop.code}`, { method: 'POST', token: admin });
  assert.equal(run.http, 200, run.body.message);
  assert.equal(run.data.length, 1);
  const st = run.data[0];
  assert.equal(st.netAmount, expected);
  assert.equal(st.orderCount, 2);
  assert.equal(st.status, 'TRANSFERRED');
  assert.match(st.transferRef, /^FT/);
  const rerun = await api(`/api/orders/settlements/run?customerCode=${shop.code}`, { method: 'POST', token: admin });
  assert.equal(rerun.data.length, 0);
  const oa = await orderOf(shop.token, a.trackingCode);
  assert.equal(oa.codStatus, 'SETTLED');
  assert.equal(oa.settlementCode, st.settlementCode);
  const mine = await api('/api/orders/settlements/my', { token: shop.token });
  assert.equal(mine.data[0].settlementCode, st.settlementCode);
  const complaints = await api('/api/orders/complaints/my', { token: shop.token });
  assert.equal(complaints.data[0].settlementCode, st.settlementCode);
  const rec = await api('/api/orders/settlements/reconciliation', { token: admin });
  assert.ok(rec.data.settlements.some((x) => x.settlementCode === st.settlementCode));
  pass('UC29', 'Đối soát & chuyển tiền cho Shop', `${st.settlementCode}: ${st.orderCount} đơn, thực trả ${st.netAmount}đ (${st.transferRef}); chạy lại -> không trùng; bồi thường gắn kỳ đối soát`);
}

// ---------------------------------------------------------------------------
// UC23: Thống kê thu nhập shipper
// ---------------------------------------------------------------------------
async function uc23(ctx) {
  const { admin, shop1 } = ctx;
  const ship = await newShipper(ctx);
  const ok = await createOrder(shop1);
  const bad = await createOrder(shop1);
  for (const x of [ok, bad]) await assign(admin, x.trackingCode, ship.code);
  await runToDelivery(ship.token, ok.trackingCode);
  await runToDelivery(ship.token, bad.trackingCode, { deliver: false });
  const fail = await api(`/api/dispatch/orders/${bad.trackingCode}/fail`, { method: 'POST', token: ship.token, body: { reason: 'Khách hẹn giao lại (E2E)' } });
  assert.equal(fail.http, 200, fail.body.message);

  const st = await api('/api/dispatch/shipper/stats?days=7', { token: ship.token });
  assert.equal(st.http, 200, st.body.message);
  const expectedEarning = 2 * 2000 + (8000 + Math.round((ok.shippingFee * 10) / 100 / 100) * 100) + 3000;
  assert.equal(st.data.daily.length, 7);
  assert.equal(st.data.today.pickups, 2);
  assert.equal(st.data.today.delivered, 1);
  assert.equal(st.data.today.failed, 1);
  assert.equal(st.data.today.earnings, expectedEarning);
  assert.equal(st.data.today.codCollected, ok.codAmount);
  assert.equal(st.data.totals.successRate, 50);
  const range = await api('/api/dispatch/shipper/stats?days=40', { token: ship.token });
  assert.equal(range.data.errorCode, 'ERR_INVALID_RANGE');
  const byAdmin = await api(`/api/dispatch/shipper/stats?days=1&shipperCode=${ship.code}`, { token: admin });
  assert.equal(byAdmin.data.today.earnings, expectedEarning);
  const byShop = await api('/api/dispatch/shipper/stats', { token: shop1 });
  assert.equal(byShop.http, 403);
  pass('UC23', 'Thống kê thu nhập & hiệu suất', `hôm nay: 2 lấy, 1 giao, 1 thất bại, thu nhập ${expectedEarning}đ, tỷ lệ 50%; days=40 -> ERR_INVALID_RANGE`);
}

// ---------------------------------------------------------------------------
// UC28: Cấu hình bảng giá & báo cáo
// ---------------------------------------------------------------------------
async function uc28(ctx) {
  const { admin, shop1 } = ctx;
  const cur = await api('/api/orders/fee-config', { token: shop1 });
  assert.equal(cur.http, 200);
  const original = cur.data;
  const { version, createdAt, createdBy, note, ...rule } = original;
  const sample = {
    senderAddress: '120 Lê Lợi',
    senderDistrict: 'Quận 1',
    receiverAddress: '88 Võ Văn Ngân',
    receiverDistrict: 'TP. Thủ Đức',
    actualWeightGram: 1200,
    lengthCm: 20,
    widthCm: 15,
    heightCm: 10,
  };
  const before = await api('/api/orders/calculate-fee', { method: 'POST', body: sample });

  const denied = await api('/api/orders/fee-config', { method: 'PUT', token: shop1, body: { ...rule, note: 'x' } });
  assert.equal(denied.http, 403);
  const noNote = await api('/api/orders/fee-config', { method: 'PUT', token: admin, body: { ...rule, note: '' } });
  assert.equal(noNote.http, 400);
  const negative = await api('/api/orders/fee-config', { method: 'PUT', token: admin, body: { ...rule, baseFee: -1, note: 'Sai' } });
  assert.equal(negative.http, 400);

  try {
    const upd = await api('/api/orders/fee-config', { method: 'PUT', token: admin, body: { ...rule, baseFee: rule.baseFee + 5000, surchargePercent: 10, note: 'Phụ phí cao điểm cuối năm (E2E)' } });
    assert.equal(upd.http, 200, upd.body.message);
    assert.equal(upd.data.version, version + 1);
    const after = await api('/api/orders/calculate-fee', { method: 'POST', body: sample });
    assert.equal(after.data.feeConfigVersion, upd.data.version);
    assert.ok(after.data.surchargeFee > 0);
    assert.ok(after.data.shippingFee > before.data.shippingFee);
    const o = await createOrder(shop1, sample);
    assert.equal(o.shippingFee, after.data.shippingFee);
    const hist = await api('/api/orders/fee-config/history', { token: admin });
    assert.equal(hist.data[0].version, upd.data.version);
    pass('UC28', 'Cập nhật bảng giá có phiên bản', `v${version} -> v${upd.data.version}: cước mẫu ${before.data.shippingFee}đ -> ${after.data.shippingFee}đ (phụ phí ${after.data.surchargeFee}đ), đơn mới áp dụng ngay`);
  } finally {
    const restore = await api('/api/orders/fee-config', { method: 'PUT', token: admin, body: { ...rule, note: 'Khôi phục bảng giá sau kiểm thử E2E' } });
    assert.equal(restore.http, 200, restore.body.message);
  }
  const restored = await api('/api/orders/calculate-fee', { method: 'POST', body: sample });
  assert.equal(restored.data.shippingFee, before.data.shippingFee);

  const today = new Date().toISOString().slice(0, 10);
  const weekAgo = new Date(Date.now() - 6 * 86400000).toISOString().slice(0, 10);
  const rep = await api(`/api/orders/reports/summary?from=${weekAgo}&to=${today}`, { token: admin });
  assert.equal(rep.http, 200, rep.body.message);
  assert.ok(rep.data.totalOrders > 0);
  assert.equal(rep.data.daily.length, 7);
  assert.ok(rep.data.revenue > 0);
  const badRange = await api(`/api/orders/reports/summary?from=${today}&to=${weekAgo}`, { token: admin });
  assert.equal(badRange.data.errorCode, 'ERR_INVALID_RANGE');
  const byShop = await api('/api/orders/reports/summary', { token: shop1 });
  assert.equal(byShop.http, 403);
  pass('UC28', 'Báo cáo vận hành & khôi phục giá', `7 ngày: ${rep.data.totalOrders} đơn, doanh thu ${rep.data.revenue}đ, thành công ${rep.data.successRate}%; from>to -> lỗi; bảng giá đã khôi phục`);
}

// ---------------------------------------------------------------------------
// UC07: Mẫu hàng & tạo đơn hàng loạt từ CSV
// ---------------------------------------------------------------------------
async function uc07(ctx) {
  const shop = await newShop();
  const tplBody = { name: 'Hộp giày', itemName: 'Giày thể thao', weightGram: 900, lengthCm: 32, widthCm: 22, heightCm: 12, codAmount: 450000, note: 'Cho xem hàng' };
  const t = await api('/api/orders/templates', { method: 'POST', token: shop.token, body: tplBody });
  assert.equal(t.http, 201, t.body.message);
  const dup = await api('/api/orders/templates', { method: 'POST', token: shop.token, body: tplBody });
  assert.equal(dup.http, 409);
  assert.equal(dup.data.errorCode, 'ERR_TEMPLATE_NAME_EXISTS');
  const upd = await api(`/api/orders/templates/${t.data.id}`, { method: 'PUT', token: shop.token, body: { ...tplBody, weightGram: 1000 } });
  assert.equal(upd.data.weightGram, 1000);
  const foreign = await api(`/api/orders/templates/${t.data.id}`, { method: 'DELETE', token: ctx.shop2 });
  assert.equal(foreign.data.errorCode, 'ERR_TEMPLATE_NOT_FOUND');
  pass('UC07', 'Quản lý mẫu hàng', `"${t.data.name}" tạo/sửa OK; trùng tên -> 409; shop khác xóa -> ERR_TEMPLATE_NOT_FOUND`);

  const sampleRes = await fetch(`${GATEWAY}/api/orders/bulk/sample`, { headers: { Authorization: `Bearer ${shop.token}` } });
  const sample = await sampleRes.text();
  assert.equal(sampleRes.status, 200);
  assert.ok(sample.replace(/^﻿/, '').startsWith('receiverName,receiverPhone'));

  const header = 'receiverName,receiverPhone,receiverAddress,receiverDistrict,itemName,weightGram,lengthCm,widthCm,heightCm,codAmount,note,template';
  const rows = [
    'Nguyễn Văn A,0901000001,10 Lê Lợi,Quận 3,Áo thun,500,30,20,5,150000,,',
    '"Trần Thị B",0901000002,"25 Nguyễn Thị Thập, P. Tân Phú",Quận 7,,,,,,,Giao giờ HC,Hộp giày',
    'Lê C,12345,5 Hai Bà Trưng,Quận 1,Sách,300,20,15,3,0,,',
  ];
  const base = { senderAddress: '120 Lê Lợi', senderDistrict: 'Quận 1' };
  const dry = await api('/api/orders/bulk', { method: 'POST', token: shop.token, body: { ...base, csvContent: [header, ...rows].join('\n'), dryRun: true } });
  assert.equal(dry.http, 200, dry.body.message);
  assert.equal(dry.data.totalRows, 3);
  assert.equal(dry.data.validRows, 2);
  // số dòng tính như bảng tính: dòng 1 là tiêu đề
  assert.deepEqual(dry.data.errors.map((e) => [e.row, e.field]), [[4, 'receiverPhone']]);
  assert.equal(dry.data.preview.find((p) => p.row === 3).weightGram, 1000, 'dòng 3 phải lấy thông số từ mẫu');
  const reject = await api('/api/orders/bulk', { method: 'POST', token: shop.token, body: { ...base, csvContent: [header, ...rows].join('\n'), dryRun: false } });
  assert.equal(reject.http, 400);
  assert.equal(reject.data.errorCode, 'ERR_BULK_INVALID');
  const before = (await api('/api/orders/my', { token: shop.token })).data.length;
  assert.equal(before, 0, 'file lỗi không được tạo đơn nào');
  pass('UC07', 'Kiểm tra file CSV (dry-run)', '3 dòng: 2 hợp lệ, lỗi dòng 4 (receiverPhone); dòng 3 lấy thông số mẫu "Hộp giày"; tạo khi còn lỗi -> 400 (không tạo đơn nào)');

  rows[2] = 'Lê C,0901000003,5 Hai Bà Trưng,Quận 1,Sách,300,20,15,3,0,,';
  const created = await api('/api/orders/bulk', { method: 'POST', token: shop.token, body: { ...base, csvContent: '\uFEFF' + [header, ...rows].join('\r\n'), dryRun: false } });
  assert.equal(created.http, 201, created.body.message);
  assert.equal(created.data.created.length, 3);
  const codes = created.data.created.map((o) => o.trackingCode);
  await eventually(async () => {
    const tr = await api(`/api/tracking/${codes[2]}`, { token: shop.token });
    assert.equal(tr.http, 200);
  }, 'Đơn tạo loạt chưa đồng bộ Tracking');
  const my = await api('/api/orders/my', { token: shop.token });
  assert.equal(my.data.length, 3);
  const tooMany = await api('/api/orders/bulk', { method: 'POST', token: shop.token, body: { ...base, csvContent: [header, ...Array(201).fill(rows[0])].join('\n'), dryRun: true } });
  assert.equal(tooMany.data.errorCode, 'ERR_BULK_TOO_MANY_ROWS');
  const del = await api(`/api/orders/templates/${t.data.id}`, { method: 'DELETE', token: shop.token });
  assert.equal(del.http, 200);
  const byShipper = await api('/api/orders/bulk', { method: 'POST', token: ctx.shipper1, body: { ...base, csvContent: header, dryRun: true } });
  assert.equal(byShipper.http, 403);
  pass('UC07', 'Tạo đơn hàng loạt', `tạo ${codes.length} đơn (${codes.join(', ')}), đồng bộ Tracking; >200 dòng -> lỗi; Shipper -> 403`);
}


// ---------------------------------------------------------------------------
// UC19 + UC31: Lộ trình tối ưu, GPS, vị trí tài xế trên trang công khai
// ---------------------------------------------------------------------------
async function uc19(ctx) {
  const { admin, shop1 } = ctx;
  const ship = await newShipper(ctx, 'HUB-Q1');
  const districts = ['Quận 7', 'Quận Bình Thạnh', 'Quận 3', 'TP. Thủ Đức'];
  const orders = [];
  for (const d of districts) {
    const o = await createOrder(shop1, { receiverDistrict: d, receiverAddress: `E2E ${d}` });
    await assign(admin, o.trackingCode, ship.code);
    orders.push(o);
  }
  const route = await api('/api/dispatch/shipper/route?type=pickup', { token: ship.token });
  assert.equal(route.http, 200, route.body.message);
  assert.equal(route.data.totalStops, 4);
  assert.deepEqual(route.data.stops.map((s) => s.sequence), [1, 2, 3, 4]);
  assert.ok(route.data.totalDistanceKm <= route.data.naiveDistanceKm + 1e-9);
  assert.equal(route.data.origin.source, 'HUB');
  assert.ok(route.data.googleMapsUrl.startsWith('https://www.google.com/maps/dir/'));
  const badType = await api('/api/dispatch/shipper/route?type=fly', { token: ship.token });
  assert.equal(badType.data.errorCode, 'ERR_INVALID_ROUTE_TYPE');
  pass('UC19', 'Lộ trình lấy hàng', `4 điểm lấy (cùng địa chỉ shop): ${route.data.totalDistanceKm} km, xuất phát từ bưu cục; loại tuyến sai -> ERR_INVALID_ROUTE_TYPE`);

  for (const o of orders) await runToDelivery(ship.token, o.trackingCode, { deliver: false });
  const del = await api('/api/dispatch/shipper/route?type=delivery', { token: ship.token });
  assert.equal(del.data.totalStops, 4);
  assert.equal(del.data.totalCodAmount, orders.reduce((s, o) => s + o.codAmount, 0));
  assert.ok(del.data.totalDistanceKm <= del.data.naiveDistanceKm + 1e-9);
  assert.equal(new Set(del.data.stops.map((x) => x.district)).size, 4);
  assert.ok(del.data.stops.every((x) => x.navigationUrl.startsWith('https://www.google.com/maps/')));
  pass('UC19', 'Lộ trình giao hàng tối ưu', `4 điểm giao ở 4 quận: ${del.data.totalDistanceKm} km (thứ tự gán ban đầu ${del.data.naiveDistanceKm} km, tiết kiệm ${del.data.savedPercent}%), ~${del.data.estimatedDurationMinutes} phút, COD ${del.data.totalCodAmount}đ`);

  await api('/api/dispatch/shipper/status', { method: 'PATCH', token: ship.token, body: { isOnline: false } });
  const offline = await api('/api/dispatch/shipper/location', { method: 'POST', token: ship.token, body: { lat: 10.78, lng: 106.7 } });
  assert.equal(offline.data.errorCode, 'ERR_SHIPPER_OFFLINE');
  await api('/api/dispatch/shipper/status', { method: 'PATCH', token: ship.token, body: { isOnline: true } });
  const outside = await api('/api/dispatch/shipper/location', { method: 'POST', token: ship.token, body: { lat: 48.85, lng: 2.35 } });
  assert.equal(outside.data.errorCode, 'ERR_LOCATION_OUT_OF_RANGE');
  const loc = await api('/api/dispatch/shipper/location', { method: 'POST', token: ship.token, body: { lat: 10.7626, lng: 106.6602, accuracy: 15 } });
  assert.equal(loc.http, 200, loc.body.message);
  const gpsRoute = await api('/api/dispatch/shipper/route?type=delivery', { token: ship.token });
  assert.equal(gpsRoute.data.origin.source, 'GPS');
  pass('UC31', 'Shipper gửi vị trí GPS', 'OFFLINE -> ERR_SHIPPER_OFFLINE, ngoài VN -> ERR_LOCATION_OUT_OF_RANGE; vị trí hợp lệ -> lộ trình giao xuất phát từ GPS');

  const pub = await api(`/api/dispatch/public/orders/${orders[0].trackingCode}/shipper-location`);
  assert.equal(pub.http, 200);
  assert.equal(pub.data.available, true);
  assert.ok(!('shipperName' in pub.data), 'vị trí công khai không được kèm tên tài xế (chỉ hiện sau khi xác minh SĐT)');
  assert.ok(pub.data.distanceKm > 0 && pub.data.etaMinutes >= 1);
  assert.ok(!('phone' in pub.data) && !('shipperCode' in pub.data));
  const created = await createOrder(shop1);
  const notYet = await eventually(async () => {
    const r = await api(`/api/dispatch/public/orders/${created.trackingCode}/shipper-location`);
    assert.equal(r.http, 200, r.body.message);
    return r;
  }, 'Dispatch chưa nhận order.created');
  assert.equal(notYet.data.available, false);
  pass('UC31', 'Vị trí tài xế trên trang tra cứu công khai', `${orders[0].trackingCode}: tài xế (ẩn tên) cách ${pub.data.distanceKm} km, ~${pub.data.etaMinutes} phút (không cần đăng nhập); đơn chưa giao -> ẩn`);
}

// ---------------------------------------------------------------------------
// UC33: Ảnh minh chứng giao hàng
// ---------------------------------------------------------------------------
const PNG_1PX = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');

async function upload(token, trackingCode, bytes, filename, type) {
  const form = new FormData();
  form.append('photo', new Blob([bytes], { type }), filename);
  const res = await fetch(`${GATEWAY}/api/dispatch/orders/${trackingCode}/proof`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: form,
  });
  const json = await res.json();
  return { http: res.status, body: json, data: json.data };
}

async function uc33(ctx) {
  const { admin, shop1 } = ctx;
  const ship = await newShipper(ctx);
  const other = await newShipper(ctx);
  const o = await createOrder(shop1);
  await assign(admin, o.trackingCode, ship.code);
  const early = await upload(ship.token, o.trackingCode, PNG_1PX, 'proof.png', 'image/png');
  assert.equal(early.data.errorCode, 'ERR_INVALID_STATE_FOR_PROOF');
  await runToDelivery(ship.token, o.trackingCode, { deliver: false });
  const notMine = await upload(other.token, o.trackingCode, PNG_1PX, 'proof.png', 'image/png');
  assert.equal(notMine.data.errorCode, 'ERR_NOT_ASSIGNED_SHIPPER');
  const fake = await upload(ship.token, o.trackingCode, Buffer.from('not really an image'), 'proof.png', 'image/png');
  assert.equal(fake.data.errorCode, 'ERR_PROOF_INVALID_TYPE');
  const big = await upload(ship.token, o.trackingCode, Buffer.concat([PNG_1PX, Buffer.alloc(5 * 1024 * 1024)]), 'big.png', 'image/png');
  assert.ok([400, 413].includes(big.http), `ảnh quá lớn phải bị chặn (http ${big.http})`);
  const up = await upload(ship.token, o.trackingCode, PNG_1PX, 'proof.png', 'image/png');
  assert.equal(up.http, 201, up.body.message);
  assert.match(up.data.proofImageUrl, /^\/api\/dispatch\/proofs\/[A-Z0-9]+-\d+-[0-9a-f]{8}\.png$/);
  pass('UC33', 'Tải ảnh minh chứng', `${up.data.proofImageUrl}; chưa đi giao -> ERR_INVALID_STATE_FOR_PROOF, shipper khác -> ERR_NOT_ASSIGNED_SHIPPER, giả ảnh -> ERR_PROOF_INVALID_TYPE, >5MB -> ${big.http}`);

  const img = await fetch(`${GATEWAY}${up.data.proofImageUrl}`, { headers: { Authorization: `Bearer ${shop1}` } });
  assert.equal(img.status, 200);
  assert.equal(img.headers.get('content-type'), 'image/png');
  assert.ok(Buffer.from(await img.arrayBuffer()).equals(PNG_1PX));
  const anon = await fetch(`${GATEWAY}${up.data.proofImageUrl}`);
  assert.equal(anon.status, 401);
  const traversal = await fetch(`${GATEWAY}/api/dispatch/proofs/..%2F..%2Fpackage.json`, { headers: { Authorization: `Bearer ${shop1}` } });
  assert.ok([400, 404].includes(traversal.status), `path traversal phải bị chặn (http ${traversal.status})`);

  const done = await api(`/api/dispatch/orders/${o.trackingCode}/deliver`, { method: 'POST', token: ship.token, body: { proofImageUrl: up.data.proofImageUrl, codCollected: true } });
  assert.equal(done.http, 200, done.body.message);
  await eventually(async () => {
    const t = await api(`/api/tracking/${o.trackingCode}`, { token: shop1 });
    assert.equal(t.data.proofImageUrl, up.data.proofImageUrl);
  }, 'Tracking chưa có ảnh minh chứng');
  const late = await upload(ship.token, o.trackingCode, PNG_1PX, 'proof.png', 'image/png');
  assert.equal(late.data.errorCode, 'ERR_INVALID_STATE_FOR_PROOF');
  pass('UC33', 'Xem ảnh & gắn vào vận đơn', `ảnh tải về đúng byte (cần JWT, không token -> 401, path traversal -> ${traversal.status}); giao thành công -> Tracking hiển thị ảnh`);
}

// ---------------------------------------------------------------------------
// UC32: SMS / Email mô phỏng qua outbox
// ---------------------------------------------------------------------------
async function uc32(ctx) {
  const { admin, shop1 } = ctx;
  const ship = await newShipper(ctx);
  const o = await createOrder(shop1, { receiverPhone: '0912345678' });
  await assign(admin, o.trackingCode, ship.code);
  await runToDelivery(ship.token, o.trackingCode);

  const box = await eventually(async () => {
    const r = await api(`/api/notifications/outbox?channel=SMS&trackingCode=${o.trackingCode}`, { token: admin });
    assert.equal(r.data.items.length, 2, `có ${r.data.items.length} SMS`);
    assert.ok(r.data.items.every((m) => m.status === 'SENT'), 'SMS chưa gửi xong');
    return r.data.items;
  }, 'SMS cho người nhận chưa được gửi');
  assert.ok(box.every((m) => m.recipient === '0912345678' && m.providerMessageId.startsWith('SMS-')));
  assert.ok(box.some((m) => m.body.includes('dang duoc giao')) && box.some((m) => m.body.includes('da giao thanh cong')));
  const pub = await api(`/api/tracking/${o.trackingCode}`);
  assert.equal(pub.data.receiverPhone, null, 'chỉ có mã vận đơn thì không thấy SĐT (kể cả bản che)');
  const pubVerified = await api(`/api/tracking/${o.trackingCode}`, { headers: { 'X-Receiver-Phone-Last4': '5678' } });
  assert.equal(pubVerified.data.receiverPhone, '091****678');
  pass('UC32', 'SMS cho người nhận khi đi giao / đã giao', `${o.trackingCode}: 2 SMS -> 0912345678 SENT (${box.map((m) => m.providerMessageId).join(', ')}); tra cứu công khai ẩn SĐT, xác minh 4 số cuối -> 091****678`);

  const bad = await createOrder(shop1, { receiverPhone: '0999999999' });
  await assign(admin, bad.trackingCode, ship.code);
  await runToDelivery(ship.token, bad.trackingCode, { deliver: false });
  const failed = await waitLong(async () => {
    const r = await api(`/api/notifications/outbox?channel=SMS&trackingCode=${bad.trackingCode}`, { token: admin });
    const m = r.data.items[0];
    assert.ok(m && m.status === 'FAILED', `trạng thái hiện tại: ${m?.status} (${m?.attempts} lần)`);
    return m;
  }, 'SMS lỗi chưa hết lượt retry');
  assert.equal(failed.attempts, 3);
  assert.equal(failed.lastError, 'PROVIDER_TIMEOUT');
  assert.equal(failed.logs.length, 3);
  const retry = await api(`/api/notifications/outbox/${failed.messageId}/retry`, { method: 'POST', token: admin });
  assert.equal(retry.http, 200);
  assert.equal(retry.data.attempts, 4);
  assert.equal(retry.data.status, 'PENDING', 'còn lượt retry tự động sau khi gửi lại thủ công');
  const sentRetry = await api(`/api/notifications/outbox/${box[0].messageId}/retry`, { method: 'POST', token: admin });
  assert.equal(sentRetry.http, 409);
  assert.equal(sentRetry.data.errorCode, 'ERR_OUTBOX_ALREADY_SENT');
  pass('UC32', 'Retry khi nhà cung cấp lỗi', 'SMS tới 0999999999: 3 lần PROVIDER_TIMEOUT (backoff) -> FAILED; Admin gửi lại -> lần 4; tin đã SENT -> 409');

  const byShop = await api('/api/notifications/outbox', { token: shop1 });
  assert.equal(byShop.http, 403);
  const badFilter = await api('/api/notifications/outbox?channel=FAX', { token: admin });
  assert.equal(badFilter.data.errorCode, 'ERR_INVALID_CHANNEL');
  const all = await api('/api/notifications/outbox?status=SENT', { token: admin });
  assert.ok(all.data.summary.sent >= 2);
  pass('UC32', 'Nhật ký gửi tin cho Admin', `lọc SENT: ${all.data.summary.sent} tin; Shop xem -> 403, kênh FAX -> ERR_INVALID_CHANNEL`);
}

// ---------------------------------------------------------------------------
// UC30: Thanh toán cước online qua cổng Sandbox
// ---------------------------------------------------------------------------
const CARD_OK = { cardNumber: '9704198526191432198', cardHolder: 'NGUYEN VAN A', issueDate: '07/15', otp: '123456' };
const CARD_NO_FUND = { ...CARD_OK, cardNumber: '9704195798459170488' };

async function startPayment(token, trackingCode) {
  const p = await api(`/api/orders/${trackingCode}/payments`, { method: 'POST', token });
  assert.equal(p.http, 201, p.body.message);
  const u = new URL(p.data.paymentUrl);
  return {
    created: p.data,
    url: u,
    signed: {
      txnRef: u.searchParams.get('txnRef'),
      amount: Number(u.searchParams.get('amount')),
      expire: Number(u.searchParams.get('expire')),
      secureHash: u.searchParams.get('secureHash'),
    },
  };
}

async function uc30(ctx) {
  const { shop2, admin } = ctx;
  const shop = await newShop();
  const o = await createOrder(shop.token);

  const foreign = await api(`/api/orders/${o.trackingCode}/payments`, { method: 'POST', token: shop2 });
  assert.equal(foreign.data.errorCode, 'ERR_NOT_ORDER_OWNER');
  const p1 = await startPayment(shop.token, o.trackingCode);
  assert.equal(p1.url.pathname, '/payment/sandbox');
  assert.equal(p1.signed.amount, o.shippingFee);
  const session = await api('/api/orders/payments/sandbox/session', { method: 'POST', body: p1.signed });
  assert.equal(session.http, 200, session.body.message);
  assert.equal(session.data.testCards.length, 2);
  const tampered = await api('/api/orders/payments/sandbox/session', { method: 'POST', body: { ...p1.signed, amount: 1000 } });
  assert.equal(tampered.data.errorCode, 'ERR_PAYMENT_INVALID_SIGNATURE');
  const noFund = await api('/api/orders/payments/sandbox/pay', { method: 'POST', body: { ...p1.signed, ...CARD_NO_FUND } });
  assert.equal(noFund.data.status, 'FAILED');
  assert.equal(noFund.data.responseCode, '51');
  pass('UC30', 'Tạo giao dịch & cổng Sandbox', `${p1.signed.txnRef}: ${p1.signed.amount}đ, URL ký HMAC; sửa số tiền -> ERR_PAYMENT_INVALID_SIGNATURE; thẻ hết tiền -> FAILED (51)`);

  const p2 = await startPayment(shop.token, o.trackingCode);
  const otp = await api('/api/orders/payments/sandbox/pay', { method: 'POST', body: { ...p2.signed, ...CARD_OK, otp: '000000' } });
  assert.equal(otp.data.responseCode, '13');
  const p3 = await startPayment(shop.token, o.trackingCode);
  const cancel = await api('/api/orders/payments/sandbox/cancel', { method: 'POST', body: p3.signed });
  assert.equal(cancel.data.status, 'CANCELLED');
  assert.equal(cancel.data.responseCode, '24');
  const p4 = await startPayment(shop.token, o.trackingCode);
  const okPay = await api('/api/orders/payments/sandbox/pay', { method: 'POST', body: { ...p4.signed, ...CARD_OK } });
  assert.equal(okPay.http, 200, okPay.body.message);
  assert.equal(okPay.data.status, 'SUCCESS');
  assert.equal(okPay.data.responseCode, '00');
  assert.ok(okPay.data.returnUrl.includes('/shop?payment=success'));
  const replay = await api('/api/orders/payments/sandbox/pay', { method: 'POST', body: { ...p4.signed, ...CARD_NO_FUND } });
  assert.equal(replay.data.status, 'SUCCESS', 'IPN phải lũy đẳng');
  pass('UC30', 'Thanh toán thành công', `sai OTP -> 13, hủy -> CANCELLED (24); thẻ hợp lệ -> SUCCESS (${okPay.data.gatewayTransactionNo}); gọi lại -> giữ nguyên SUCCESS`);

  const order = await orderOf(shop.token, o.trackingCode);
  assert.equal(order.paymentStatus, 'PAID');
  assert.equal(order.paymentMethod, 'ONLINE');
  const paidAgain = await api(`/api/orders/${o.trackingCode}/payments`, { method: 'POST', token: shop.token });
  assert.equal(paidAgain.data.errorCode, 'ERR_ALREADY_PAID');
  const status = await api(`/api/orders/payments/${p4.signed.txnRef}`, { token: shop.token });
  assert.equal(status.data.status, 'SUCCESS');
  const statusOther = await api(`/api/orders/payments/${p4.signed.txnRef}`, { token: shop2 });
  assert.equal(statusOther.http, 403);
  const statusAdmin = await api(`/api/orders/payments/${p4.signed.txnRef}`, { token: admin });
  assert.equal(statusAdmin.http, 200);
  const forged = await api('/api/orders/payments/ipn', { method: 'POST', body: { txnRef: p4.signed.txnRef, amount: String(p4.signed.amount), responseCode: '00', secureHash: 'abc' } });
  assert.equal(forged.data.errorCode, 'ERR_PAYMENT_INVALID_SIGNATURE');
  await eventually(async () => {
    const n = await api('/api/notifications/my', { token: shop.token });
    assert.ok(n.data.some((x) => x.category === 'PAYMENT' && x.trackingCode === o.trackingCode));
  }, 'Shop chưa nhận thông báo thanh toán');
  pass('UC30', 'Ghi nhận thanh toán vào vận đơn', `${o.trackingCode} -> PAID/ONLINE; thanh toán lại -> ERR_ALREADY_PAID; shop khác xem GD -> 403; IPN giả chữ ký -> lỗi; Shop nhận thông báo`);
}

// ---------------------------------------------------------------------------
// UC11 (bảo mật): tra cứu công khai không lộ dữ liệu khách hàng
// ---------------------------------------------------------------------------
async function uc11Privacy(ctx) {
  const { admin, shop1, shop2 } = ctx;
  const ship = await newShipper(ctx, 'HUB-Q1');
  const o = await createOrder(shop1, { receiverName: 'Trần Thị Bảo Mật', receiverPhone: '0912000111', receiverAddress: '77 Đường Riêng Tư', itemName: 'Thuốc kê đơn', codAmount: 777000 });
  await assign(admin, o.trackingCode, ship.code);
  await runToDelivery(ship.token, o.trackingCode, { deliver: false });

  const view = async (token) => {
    let r;
    await eventually(async () => {
      r = await api(`/api/tracking/${o.trackingCode}`, token ? { token } : {});
      assert.equal(r.http, 200);
      assert.equal(r.data.currentStatus, 'OUT_FOR_DELIVERY');
    }, 'Tracking chưa đồng bộ OUT_FOR_DELIVERY');
    return r.data;
  };

  const anon = await view(null);
  assert.equal(anon.detailLevel, 'PUBLIC');
  const anonJson = JSON.stringify(anon);
  for (const secret of ['Trần Thị Bảo Mật', 'Mật (', '0912000111', '091****111', 'Đường Riêng Tư', 'Thuốc kê đơn', '777000', 'SHOP_01', ship.code, ship.fullName, '120 Lê Lợi']) {
    assert.ok(!anonJson.includes(secret), `bản công khai không được chứa "${secret}"`);
  }
  assert.equal(anon.receiverName, '', 'chỉ có mã vận đơn thì không thấy tên người nhận');
  assert.equal(anon.receiverPhone, null);
  assert.equal(anon.assignedShipperName, null, 'chỉ có mã vận đơn thì không thấy tên tài xế');
  assert.equal(anon.codAmount, 0);
  assert.equal(anon.assignedShipperCode, null);
  assert.ok(anon.timeline.length >= 4 && anon.timeline.every((t) => t.actorCode === ''), 'timeline công khai không có mã tác nhân');

  // Người nhận xác minh bằng 4 số cuối SĐT → thấy tên viết tắt; nhập sai → 403, sai quá 5 lần → khóa 429
  const verify = (last4) => api(`/api/tracking/${o.trackingCode}`, { headers: { 'X-Receiver-Phone-Last4': last4 } });
  const wrong = await verify('9999');
  assert.equal(wrong.http, 403);
  assert.equal(wrong.data.errorCode, 'ERR_PHONE_VERIFY_FAILED');
  const verified = await verify('0111');
  assert.equal(verified.http, 200);
  assert.equal(verified.data.detailLevel, 'PUBLIC_VERIFIED');
  assert.equal(verified.data.receiverName, 'Mật (T. T. B.)');
  assert.equal(verified.data.receiverPhone, '091****111');
  assert.equal(verified.data.codAmount, 0);
  assert.equal(verified.data.assignedShipperCode, null);
  for (let i = 0; i < 5; i++) await verify('1234');
  const locked = await verify('0111');
  assert.equal(locked.http, 429, 'sai quá 5 lần phải khóa xác minh kể cả khi sau đó nhập đúng');
  assert.equal(locked.data.errorCode, 'ERR_PHONE_VERIFY_LOCKED');

  const owner = await view(shop1);
  assert.equal(owner.detailLevel, 'FULL');
  assert.equal(owner.receiverName, 'Trần Thị Bảo Mật');
  assert.equal(owner.codAmount, 777000);
  assert.equal(owner.receiverPhone, '091****111');
  const shipperView = await view(ship.token);
  assert.equal(shipperView.detailLevel, 'FULL');
  const adminView = await view(admin);
  assert.equal(adminView.detailLevel, 'FULL');
  const otherShop = await view(shop2);
  assert.equal(otherShop.detailLevel, 'PUBLIC', 'shop khác chỉ thấy bản công khai');

  const spoof = await fetch(`${GATEWAY}/api/tracking/${o.trackingCode}`, { headers: { 'X-User-Code': 'SHOP_01', 'X-User-Role': 'ROLE_ADMIN' } });
  assert.equal((await spoof.json()).data.detailLevel, 'PUBLIC', 'header danh tính giả phải bị Gateway loại bỏ');
  const recentRes = await api('/api/tracking/recent/public');
  assert.equal(recentRes.http, 200, 'API tóm tắt vận đơn mẫu FDeli hoạt động');
  assert.ok(Array.isArray(recentRes.data) && recentRes.data.every((x) => !x.receiverPhone && !x.receiverName && !x.codAmount), 'recent/public không được lộ thông tin nhạy cảm');
  pass('UC11', 'Tra cứu công khai không lộ dữ liệu', `${o.trackingCode}: khách vãng lai/shop khác -> PUBLIC (không tên người, SĐT, COD/hàng hóa/địa chỉ/mã tài xế); đúng 4 số cuối SĐT -> PUBLIC_VERIFIED (tên "${verified.data.receiverName}"), sai 5 lần -> khóa; chủ đơn, tài xế được gán, Admin -> FULL; header giả bị bỏ; recent/public chỉ trả tóm tắt an toàn`);
}

// ---------------------------------------------------------------------------
// UC26 mở rộng: Gợi ý / tự động gán đơn (Admin bấm; chế độ tự động hoàn toàn mặc định TẮT)
// ---------------------------------------------------------------------------
async function uc26Auto(ctx) {
  const { admin, shop1, shipper1 } = ctx;
  const denied = await api('/api/dispatch/assign/auto/preview', { method: 'POST', token: shop1, body: {} });
  assert.equal(denied.http, 403);
  const deniedShipper = await api('/api/dispatch/assign/auto/settings', { method: 'PATCH', token: shipper1, body: { enabled: true } });
  assert.equal(deniedShipper.http, 403);
  const settings = await api('/api/dispatch/assign/auto/settings', { token: admin });
  assert.equal(settings.http, 200);
  assert.equal(settings.data.enabled, false, 'Chế độ tự động hoàn toàn phải mặc định TẮT để giữ luồng UC26 thủ công');
  const bad = await api('/api/dispatch/assign/auto/settings', { method: 'PATCH', token: admin, body: { maxActiveOrders: 0 } });
  assert.equal(bad.http, 400);
  pass('UC26A', 'Phân quyền & cấu hình mặc định', `Shop/Shipper -> 403; mặc định TẮT, tối đa ${settings.data.maxActiveOrders} đơn/tài xế; giới hạn 0 -> 400`);

  // Đơn mới ở CREATED; gợi ý chọn tài xế ONLINE cùng bưu cục, đang giữ ít đơn nhất
  await api('/api/dispatch/shipper/status', { method: 'PATCH', token: shipper1, body: { isOnline: true } });
  const o = await createOrder(shop1);
  const created = await eventually(async () => {
    const d = await api(`/api/dispatch/dashboard?search=${o.trackingCode}`, { token: admin });
    assert.equal(d.data.orders[0]?.orderStatus, 'CREATED');
    return d.data;
  }, 'Dispatch chưa nhận đơn mới');
  const order = created.orders[0];
  const preview = await api('/api/dispatch/assign/auto/preview', { method: 'POST', token: admin, body: { trackingCodes: [o.trackingCode] } });
  assert.equal(preview.http, 200, preview.body.message);
  const item = preview.data.items[0];
  const candidates = created.shippers.filter((s) => s.isOnline && s.hubCode === order.hubCode && s.activeOrdersCount < preview.data.maxActiveOrders);
  const chosen = created.shippers.find((s) => s.shipperCode === item.shipperCode);
  assert.ok(chosen, `Phải gợi ý được tài xế: ${item.reason}`);
  assert.equal(chosen.hubCode, order.hubCode);
  assert.equal(chosen.isOnline, true);
  assert.equal(chosen.activeOrdersCount, Math.min(...candidates.map((s) => s.activeOrdersCount)));
  const still = await api(`/api/dispatch/dashboard?search=${o.trackingCode}`, { token: admin });
  assert.equal(still.data.orders[0].orderStatus, 'CREATED', 'Xem trước không được thay đổi dữ liệu');
  pass('UC26A', 'Gợi ý gán', `${o.trackingCode} -> ${item.shipperCode} (${item.reason}); xem trước không đổi trạng thái`);

  const run = await api('/api/dispatch/assign/auto', { method: 'POST', token: admin, body: { trackingCodes: [o.trackingCode] } });
  assert.equal(run.http, 200, run.body.message);
  assert.equal(run.data.assigned, 1);
  await eventually(async () => {
    const t = await api(`/api/tracking/${o.trackingCode}`, { token: shop1 });
    assert.equal(t.data.currentStatus, 'WAITING_FOR_PICKUP');
  }, 'Tracking chưa nhận kết quả tự động gán');
  pass('UC26A', 'Admin bấm Tự động gán', `${o.trackingCode} -> WAITING_FOR_PICKUP (${item.shipperCode}), đồng bộ Tracking`);

  // Bật chế độ tự động hoàn toàn -> đơn mới được gán ngay; luôn tắt lại khi xong
  try {
    const on = await api('/api/dispatch/assign/auto/settings', { method: 'PATCH', token: admin, body: { enabled: true } });
    assert.equal(on.data.enabled, true);
    const o2 = await createOrder(shop1);
    const auto = await eventually(async () => {
      const d = await api(`/api/dispatch/dashboard?search=${o2.trackingCode}`, { token: admin });
      assert.equal(d.data.orders[0]?.orderStatus, 'WAITING_FOR_PICKUP');
      return d.data.orders[0];
    }, 'Đơn mới chưa được tự động gán');
    const t = await eventually(async () => {
      const r = await api(`/api/tracking/${o2.trackingCode}`, { token: admin });
      assert.ok(r.data.timeline.some((e) => /tự động điều phối/.test(e.description)));
      return r.data;
    }, 'Hành trình chưa ghi bước tự động điều phối');
    pass('UC26A', 'Chế độ tự động khi có đơn mới', `${o2.trackingCode} -> ${auto.assignedShipperCode} ngay khi tạo; hành trình: "${t.timeline.find((e) => /tự động/.test(e.description)).description}"`);
  } finally {
    const off = await api('/api/dispatch/assign/auto/settings', { method: 'PATCH', token: admin, body: { enabled: false } });
    assert.equal(off.data.enabled, false);
  }
}

const SUITES = {
  UC10: uc10, UC03: uc03, UC04: uc04, UC05: uc05, UC24: uc24,
  UC25: uc25, UC15: uc15, UC14: uc14, UC13: uc13, UC22: uc22, UC12: uc12, UC23: uc23,
  UC28: uc28, UC07: uc07, UC19: uc19, UC33: uc33, UC32: uc32, UC30: uc30, UC11P: uc11Privacy,
  UC26A: uc26Auto,
};

async function main() {
  const selected = process.argv.slice(2).map((s) => s.toUpperCase());
  const names = selected.length ? selected : Object.keys(SUITES);
  console.log(`=== E2E MỞ RỘNG (${names.join(', ')}) qua ${GATEWAY} ===\n`);

  const ctx = {
    shop1: await login('SHOP_01'),
    shop2: await login('SHOP_02'),
    admin: await login('ADMIN_01'),
    shipper1: await login('SHIPPER_01'),
  };

  for (const name of names) {
    const suite = SUITES[name];
    if (!suite) throw new Error(`Không có bộ test ${name}`);
    await suite(ctx);
  }
  console.log(`\n=== TỔNG KẾT: ${results.length} kịch bản PASS ===`);
}

main().catch((err) => {
  console.error('\nE2E FAILED:', err.message);
  const frame = (err.stack || '').split('\n').find((l) => l.includes('e2e-extended.mjs'));
  if (frame) console.error('  tại', frame.trim());
  process.exit(1);
});
