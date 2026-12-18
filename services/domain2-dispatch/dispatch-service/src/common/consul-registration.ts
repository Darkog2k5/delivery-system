/**
 * SOA – Service Registry: tự đăng ký Dispatch Service vào Consul qua HTTP API khi có biến CONSUL_HTTP_ADDR
 * (docker compose). Consul kiểm tra sức khỏe định kỳ qua /api/dispatch/health; Gateway tra địa chỉ
 * qua tên "dispatch-service" (lb://dispatch-service) thay vì ghi cứng host:port.
 * Không có CONSUL_HTTP_ADDR (chạy local) thì bỏ qua.
 */
const SERVICE_NAME = 'dispatch-service';

export async function registerWithConsul(port: number): Promise<(() => Promise<void>) | null> {
  const consul = process.env.CONSUL_HTTP_ADDR;
  if (!consul) return null;

  const address = process.env.SERVICE_ADDRESS || SERVICE_NAME;
  const id = `${SERVICE_NAME}-${address}-${port}`;
  const body = {
    ID: id,
    Name: SERVICE_NAME,
    Address: address,
    Port: port,
    Tags: ['nestjs', 'domain2'],
    Meta: { openapi: '/swagger-json' },
    Check: {
      HTTP: `http://${address}:${port}/api/dispatch/health`,
      Interval: '10s',
      Timeout: '3s',
      DeregisterCriticalServiceAfter: '1m',
    },
  };

  for (let attempt = 1; attempt <= 10; attempt++) {
    try {
      const res = await fetch(`${consul}/v1/agent/service/register`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      console.log(`[consul] Registered ${id} at ${address}:${port}`);
      return async () => {
        await fetch(`${consul}/v1/agent/service/deregister/${id}`, { method: 'PUT' }).catch(() => undefined);
        console.log(`[consul] Deregistered ${id}`);
      };
    } catch (err) {
      console.warn(`[consul] Register attempt ${attempt}/10 failed: ${(err as Error).message}`);
      await new Promise((r) => setTimeout(r, 3000));
    }
  }
  return null;
}
