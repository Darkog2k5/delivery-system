using System.Text.Json;
using TrackingService.Models;
using TrackingService.Services;
using Xunit;

namespace TrackingService.Tests;

public class TrackingViewPolicyTests
{
    private static TrackingReadModel Sample() => new()
    {
        TrackingCode = "SPX2026120900001",
        CustomerCode = "SHOP_01",
        SenderName = "Shop Thời Trang Sài Gòn",
        SenderDistrict = "Quận 1",
        ReceiverName = "Nguyễn Thị Lan",
        ReceiverDistrict = "TP. Thủ Đức",
        ReceiverPhone = "0909888777",
        ItemName = "Thuốc điều trị",
        CodAmount = 500000,
        ShippingFee = 32000,
        CurrentStatus = "OUT_FOR_DELIVERY",
        HubCode = "HUB-TD",
        AssignedShipperCode = "SHIPPER_01",
        AssignedShipperName = "Nguyễn Văn Tài",
        ProofImageUrl = "/api/dispatch/proofs/x.jpg",
        ReceiverSignature = "Nguyễn Thị Lan",
        Timeline =
        {
            new TrackingTimelineItem { Status = "OUT_FOR_DELIVERY", Title = "Shipper đang giao hàng đến người nhận", Description = "Tài xế Nguyễn Văn Tài (SHIPPER_01) đang giao cho Nguyễn Thị Lan tại 180 Võ Văn Ngân", Location = "180 Võ Văn Ngân, TP. Thủ Đức", ActorCode = "SHIPPER_01", HubCode = "HUB-TD" },
            new TrackingTimelineItem { Status = "PICKED_UP", Title = "Shipper đã lấy hàng thành công", Description = "Tài xế Nguyễn Văn Tài đã nhận kiện hàng từ Shop Thời Trang Sài Gòn", Location = "120 Lê Lợi, Quận 1", ActorCode = "SHIPPER_01", HubCode = "HUB-Q1" },
            new TrackingTimelineItem { Status = "IN_TRANSIT", Title = "Đang luân chuyển", Description = "Đến HUB-TD", Location = "HUB-TD", ActorCode = "HUB-TD", HubCode = "HUB-TD" },
        },
    };

    [Theory]
    [InlineData(null, null, false)]
    [InlineData("SHOP_01", "ROLE_CUSTOMER", true)]
    [InlineData("SHOP_02", "ROLE_CUSTOMER", false)]
    [InlineData("SHIPPER_01", "ROLE_SHIPPER", true)]
    [InlineData("SHIPPER_02", "ROLE_SHIPPER", false)]
    [InlineData("ADMIN_01", "ROLE_ADMIN", true)]
    [InlineData("SHOP_01", "", false)]
    public void CanSeeFull_OnlyOwnerAssignedShipperOrAdmin(string? code, string? role, bool expected)
    {
        Assert.Equal(expected, TrackingViewPolicy.CanSeeFull(Sample(), code, role));
    }

    [Fact]
    public void PublicView_HidesPersonalAndFinancialData()
    {
        var full = Sample();
        var pub = TrackingViewPolicy.ToPublic(full);
        var json = JsonSerializer.Serialize(pub);

        Assert.Equal("PUBLIC", pub.DetailLevel);
        Assert.Equal("OUT_FOR_DELIVERY", pub.CurrentStatus);
        Assert.Equal(3, pub.Timeline.Count);
        Assert.Equal("Lan (N. T.)", pub.ReceiverName);
        Assert.Equal("Tài (N. V.)", pub.AssignedShipperName);
        Assert.Equal("090****777", pub.ReceiverPhone);
        Assert.Equal(0, pub.CodAmount);
        Assert.Equal(0, pub.ShippingFee);
        Assert.Null(pub.AssignedShipperCode);
        Assert.Null(pub.ProofImageUrl);
        Assert.Null(pub.ReceiverSignature);
        foreach (var secret in new[] { "SHOP_01", "SHIPPER_01", "Shop Thời Trang", "Nguyễn Thị Lan", "Nguyễn Văn Tài", "Thuốc", "Võ Văn Ngân", "Lê Lợi", "0909888777", "500000" })
            Assert.DoesNotContain(secret, json);

        Assert.Equal("TP. Thủ Đức", pub.Timeline[0].Location);
        Assert.Equal("Quận 1", pub.Timeline[1].Location);
        Assert.Equal("HUB-TD", pub.Timeline[2].Location);
        // bản gốc không bị sửa
        Assert.Equal("Nguyễn Thị Lan", full.ReceiverName);
        Assert.Equal(500000, full.CodAmount);
    }

    [Fact]
    public void FullView_KeepsDetailsButMasksPhone()
    {
        var full = TrackingViewPolicy.ToFull(Sample());
        Assert.Equal("FULL", full.DetailLevel);
        Assert.Equal("Nguyễn Thị Lan", full.ReceiverName);
        Assert.Equal(500000, full.CodAmount);
        Assert.Equal("090****777", full.ReceiverPhone);
    }

    [Theory]
    [InlineData("Nguyễn Văn Tài", "Tài (N. V.)")]
    [InlineData("Lan", "Lan")]
    [InlineData("  ", "")]
    public void MaskPersonName_KeepsGivenNameOnly(string input, string expected)
    {
        Assert.Equal(expected, TrackingViewPolicy.MaskPersonName(input));
    }
}
