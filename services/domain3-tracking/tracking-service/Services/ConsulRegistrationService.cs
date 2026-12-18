using System.Net.Http.Json;

namespace TrackingService.Services;

/// <summary>
/// SOA – Service Registry: tự đăng ký Tracking Service vào Consul qua HTTP API khi có biến CONSUL_HTTP_ADDR
/// (docker compose), hủy đăng ký khi dừng. Consul kiểm tra sức khỏe qua /api/tracking/health;
/// Gateway tìm dịch vụ theo tên "tracking-service" (lb://tracking-service). Chạy local thì bỏ qua.
/// </summary>
public sealed class ConsulRegistrationService : IHostedService
{
    private const string ServiceName = "tracking-service";
    private readonly ILogger<ConsulRegistrationService> _logger;
    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(5) };
    private readonly string? _consul = Environment.GetEnvironmentVariable("CONSUL_HTTP_ADDR");
    private string? _serviceId;

    public ConsulRegistrationService(ILogger<ConsulRegistrationService> logger) => _logger = logger;

    public Task StartAsync(CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(_consul)) return Task.CompletedTask;
        // Đăng ký nền để không chặn quá trình khởi động nếu Consul lên chậm
        _ = Task.Run(() => RegisterWithRetryAsync(cancellationToken), CancellationToken.None);
        return Task.CompletedTask;
    }

    private async Task RegisterWithRetryAsync(CancellationToken ct)
    {
        var address = Environment.GetEnvironmentVariable("SERVICE_ADDRESS") ?? ServiceName;
        var port = int.TryParse(Environment.GetEnvironmentVariable("SERVICE_PORT"), out var p) ? p : 8084;
        var id = $"{ServiceName}-{address}-{port}";
        var body = new
        {
            ID = id,
            Name = ServiceName,
            Address = address,
            Port = port,
            Tags = new[] { "dotnet", "domain3", "cqrs" },
            Meta = new Dictionary<string, string> { ["openapi"] = "/swagger/v1/swagger.json" },
            Check = new
            {
                HTTP = $"http://{address}:{port}/api/tracking/health",
                Interval = "10s",
                Timeout = "3s",
                DeregisterCriticalServiceAfter = "1m"
            }
        };

        for (var attempt = 1; attempt <= 10 && !ct.IsCancellationRequested; attempt++)
        {
            try
            {
                var res = await _http.PutAsJsonAsync($"{_consul}/v1/agent/service/register", body, ct);
                res.EnsureSuccessStatusCode();
                _serviceId = id;
                _logger.LogInformation("[consul] Registered {Id} at {Address}:{Port}", id, address, port);
                return;
            }
            catch (Exception ex)
            {
                _logger.LogWarning("[consul] Register attempt {Attempt}/10 failed: {Message}", attempt, ex.Message);
                await Task.Delay(TimeSpan.FromSeconds(3), CancellationToken.None);
            }
        }
    }

    public async Task StopAsync(CancellationToken cancellationToken)
    {
        if (_serviceId is null || string.IsNullOrWhiteSpace(_consul)) return;
        try
        {
            await _http.PutAsync($"{_consul}/v1/agent/service/deregister/{_serviceId}", null, cancellationToken);
            _logger.LogInformation("[consul] Deregistered {Id}", _serviceId);
        }
        catch (Exception ex)
        {
            _logger.LogWarning("[consul] Deregister failed: {Message}", ex.Message);
        }
    }
}
