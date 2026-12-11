package vn.ptit.spx.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import vn.ptit.spx.android.data.DeliverConfirmBody
import vn.ptit.spx.android.data.DispatchOrder
import vn.ptit.spx.android.data.SpxApiService
import vn.ptit.spx.android.data.errorMessage
import java.io.ByteArrayOutputStream
import java.io.File

/** Đọc ảnh từ Uri, thu nhỏ cạnh dài ≤ 1600px và nén JPEG (luôn dưới giới hạn 5MB của server). */
suspend fun loadAndCompressImage(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return@withContext null
    val (w, h) = WaybillUiHelper.scaledSize(decoded.width, decoded.height)
    val scaled = if (w != decoded.width || h != decoded.height) Bitmap.createScaledBitmap(decoded, w, h, true) else decoded
    ByteArrayOutputStream().use { out ->
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        out.toByteArray()
    }
}

private fun decodePreview(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

/**
 * UC20 + UC33 – Xác nhận giao thành công kèm ảnh minh chứng.
 * Chụp bằng camera (FileProvider) hoặc chọn ảnh có sẵn (dự phòng khi dùng máy ảo),
 * tải lên POST /orders/{code}/proof rồi gọi /deliver với proofImageUrl thật.
 */
@Composable
fun DeliverWithProofDialog(
    order: DispatchOrder,
    api: SpxApiService,
    onDismiss: () -> Unit,
    onDelivered: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var receiverSign by remember { mutableStateOf(order.receiverName) }
    var codCollected by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val captureFile = remember {
        File(context.cacheDir, "proofs").apply { mkdirs() }.let { File(it, "${order.trackingCode}.jpg") }
    }
    val captureUri = remember {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", captureFile)
    }

    fun accept(uri: Uri) {
        scope.launch {
            error = null
            val bytes = try {
                loadAndCompressImage(context, uri)
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            if (bytes == null) {
                error = "Không đọc được ảnh, hãy chụp lại"
            } else {
                photoBytes = bytes
                preview = decodePreview(bytes)
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) accept(captureUri)
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { accept(it) }
    }
    // Manifest có khai báo CAMERA nên ACTION_IMAGE_CAPTURE bắt buộc quyền đã được cấp (nếu không -> SecurityException)
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePicture.launch(captureUri)
        else error = "Bạn chưa cấp quyền camera – có thể dùng \"Chọn ảnh\""
    }
    fun openCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            runCatching { takePicture.launch(captureUri) }
                .onFailure { error = "Không mở được camera – hãy dùng \"Chọn ảnh\"" }
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Giao thành công (UC20/UC33)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${order.trackingCode} · ${order.receiverName}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("${order.receiverAddress}, ${order.receiverDistrict}", fontSize = 12.sp, color = Color(0xFF475569))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF1F5F9)),
                    contentAlignment = Alignment.Center
                ) {
                    val img = preview
                    if (img != null) {
                        Image(img, contentDescription = "Ảnh minh chứng", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text("Chưa có ảnh minh chứng", color = Color(0xFF94A3B8), fontSize = 12.sp)
                    }
                }
                photoBytes?.let { Text("Ảnh: ${it.size / 1024} KB (đã nén)", fontSize = 11.sp, color = Color(0xFF64748B)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openCamera() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Chụp ảnh", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Chọn ảnh", fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = receiverSign,
                    onValueChange = { receiverSign = it },
                    label = { Text("Tên người ký nhận") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (order.codAmount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = codCollected, onCheckedChange = { codCollected = it })
                        Text("Đã thu đủ COD ${WaybillUiHelper.formatVnd(order.codAmount)}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                error?.let { Text(it, color = Color(0xFFBE123C), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && photoBytes != null && receiverSign.isNotBlank() && (order.codAmount == 0L || codCollected),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                onClick = {
                    val bytes = photoBytes ?: return@Button
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val part = MultipartBody.Part.createFormData(
                                "photo", "${order.trackingCode}.jpg", bytes.toRequestBody("image/jpeg".toMediaType())
                            )
                            val up = api.uploadProof(order.trackingCode, part)
                            val url = up.body()?.data?.proofImageUrl
                            if (!up.isSuccessful || url == null) {
                                error = up.errorMessage("Tải ảnh thất bại")
                                return@launch
                            }
                            val res = api.confirmDelivery(
                                order.trackingCode,
                                DeliverConfirmBody(
                                    proofImageUrl = url,
                                    receiverSignature = receiverSign.trim(),
                                    codCollected = if (order.codAmount > 0) codCollected else null
                                )
                            )
                            if (res.isSuccessful) {
                                onDelivered("Giao thành công ${order.trackingCode} kèm ảnh minh chứng (${bytes.size / 1024} KB)")
                            } else {
                                error = res.errorMessage("Xác nhận giao thất bại")
                            }
                        } catch (e: Exception) {
                            error = "Lỗi mạng: ${e.localizedMessage}"
                        } finally {
                            busy = false
                        }
                    }
                }
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                else Text("Tải ảnh & xác nhận")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Hủy") } }
    )
}

/** Ảnh minh chứng đã lưu trên server – tải kèm JWT (endpoint không công khai). */
@Composable
fun ProofThumbnail(api: SpxApiService, proofUrl: String, modifier: Modifier = Modifier) {
    var image by remember(proofUrl) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(proofUrl) { mutableStateOf(false) }
    LaunchedEffect(proofUrl) {
        try {
            val res = api.downloadProof(proofUrl)
            val bytes = if (res.isSuccessful) withContext(Dispatchers.IO) { res.body()?.bytes() } else null
            image = bytes?.let { withContext(Dispatchers.Default) { decodePreview(it) } }
            failed = image == null
        } catch (_: Exception) {
            failed = true
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF1F5F9)),
        contentAlignment = Alignment.Center
    ) {
        val img = image
        when {
            img != null -> Image(img, contentDescription = "Ảnh minh chứng", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            failed -> Text("Không tải được ảnh", fontSize = 11.sp, color = Color(0xFF94A3B8))
            else -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}
