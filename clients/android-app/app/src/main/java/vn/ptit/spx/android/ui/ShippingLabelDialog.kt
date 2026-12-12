package vn.ptit.spx.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import vn.ptit.spx.android.data.OrderLabel

private val FDeliOrange = Color(0xFFEE4D2D)

@Composable
fun ShippingLabelDialog(
    label: OrderLabel?,
    onDismiss: () -> Unit
) {
    if (label == null) return
    val context = LocalContext.current

    val barcodeBitmap = remember(label.barcodeValue) {
        BarcodeLabelPrinter.generateCode128Bitmap(label.barcodeValue, 520, 100)
    }
    val qrBitmap = remember(label.qrTrackingUrl) {
        BarcodeLabelPrinter.generateQrBitmap(label.qrTrackingUrl, 200)
    }
    val etaRange = WaybillUiHelper.formatEtaRange(label.estimatedDeliveryFrom, label.estimatedDeliveryTo)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Tem Vận Đơn Nhiệt FDeli A6 (${label.paperSizeMm} mm)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(BorderStroke(2.dp, Color(0xFF0F172A)), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "FDELI EXPRESS",
                                color = FDeliOrange,
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp
                            )
                            Text(
                                WaybillUiHelper.routeTypeLabel(label.routeType),
                                fontSize = 10.sp,
                                color = Color(0xFF64748B)
                            )
                        }
                        Surface(
                            color = Color(0xFF0F172A),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                label.hubCode,
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    if (barcodeBitmap != null) {
                        Image(
                            bitmap = barcodeBitmap.asImageBitmap(),
                            contentDescription = "Barcode CODE128",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                        )
                    }
                    Text(
                        label.trackingCode,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    if (etaRange != null) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = Color(0xFFECFDF5),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Giao dự kiến: $etaRange",
                                color = Color(0xFF065F46),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF8FAFC), RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    ) {
                        Text("TỪ (NGƯỜI GỬI):", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
                        Text("${label.senderName} · ${label.senderPhone}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(label.senderAddress, fontSize = 11.sp, color = Color(0xFF475569))
                    }

                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(6.dp))
                            .padding(8.dp)
                    ) {
                        Text("ĐẾN (NGƯỜI NHẬN):", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
                        Text("${label.receiverName} · ${label.receiverPhone}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(label.receiverAddress, fontSize = 11.sp, color = Color(0xFF334155))
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hàng hóa: ${label.itemName}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text("KL tính cước: ${label.chargeableWeightGram} g", fontSize = 11.sp, color = Color(0xFF475569))
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                color = Color(0xFFFFFBEB),
                                border = BorderStroke(1.dp, Color(0xFF0F172A)),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                    Text("TIỀN THU HỘ (COD)", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        WaybillUiHelper.formatVnd(label.codAmount),
                                        color = FDeliOrange,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                        if (qrBitmap != null) {
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "QR Tra cứu FDeli",
                                    modifier = Modifier.size(76.dp)
                                )
                                Text("Quét tra cứu", fontSize = 9.sp, color = Color(0xFF64748B))
                            }
                        }
                    }

                    if (!label.note.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Ghi chú: ${label.note}", fontSize = 10.sp, color = Color(0xFF475569))
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Đóng")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { BarcodeLabelPrinter.printA6Label(context, label) },
                        colors = ButtonDefaults.buttonColors(containerColor = FDeliOrange)
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("In Tem A6")
                    }
                }
            }
        }
    }
}
