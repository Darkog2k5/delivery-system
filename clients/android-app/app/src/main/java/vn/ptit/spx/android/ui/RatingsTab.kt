package vn.ptit.spx.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.ptit.spx.android.data.*

private val Amber = Color(0xFFF59E0B)
private val RatingRed = Color(0xFFBE123C)
private const val PAGE_SIZE = 10

/**
 * UC14 – Tài xế xem đánh giá của chính mình: điểm trung bình, phân bố sao,
 * toàn bộ nhận xét (lọc theo số sao, tải thêm 10 mục mỗi lần). Shop được ẩn danh.
 */
@Composable
fun RatingsTab(api: SpxApiService, refreshKey: Int) {
    var summary by remember { mutableStateOf<ShipperRatingSummary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var starFilter by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(PAGE_SIZE) }

    LaunchedEffect(refreshKey) {
        error = null
        try {
            val res = api.myRatings()
            if (res.isSuccessful) summary = res.body()?.data else error = res.errorMessage("Không tải được đánh giá")
        } catch (e: Exception) {
            error = "Lỗi mạng: ${e.localizedMessage}"
        }
    }
    LaunchedEffect(starFilter) { shown = PAGE_SIZE }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        error?.let { msg -> item { Text(msg, color = RatingRed, fontSize = 12.sp) } }
        val s = summary ?: return@LazyColumn
        if (s.ratingCount == 0) {
            item { Text("Chưa có đánh giá nào.", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(vertical = 24.dp)) }
            return@LazyColumn
        }

        item {
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
                        Text(String.format("%.2f", s.averageStars), fontSize = 30.sp, fontWeight = FontWeight.Black, color = Amber)
                        Text(stars(Math.round(s.averageStars).toInt()), color = Amber, fontSize = 14.sp)
                        Text("${s.ratingCount} lượt", fontSize = 11.sp, color = Color.Gray)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        (5 downTo 1).forEach { n ->
                            val count = s.distribution[n.toString()] ?: 0L
                            val active = starFilter == n
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (active) Color(0xFFFEF3C7) else Color.Transparent)
                                    .clickable { starFilter = if (active) 0 else n }
                            ) {
                                Text("$n★", fontSize = 12.sp, modifier = Modifier.width(28.dp))
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFFF1F5F9))
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(count.toFloat() / s.ratingCount)
                                            .background(Amber)
                                    )
                                }
                                Text("$count", fontSize = 12.sp, modifier = Modifier.width(28.dp).padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilterChip(selected = starFilter == 0, onClick = { starFilter = 0 }, label = { Text("Tất cả") })
                listOf(5, 4, 3, 2, 1).forEach { n ->
                    FilterChip(selected = starFilter == n, onClick = { starFilter = n }, label = { Text("$n★") })
                }
            }
            Text("Thông tin Shop được ẩn danh.", fontSize = 11.sp, color = Color.Gray)
        }

        val filtered = if (starFilter == 0) s.recent else s.recent.filter { it.stars == starFilter }
        if (filtered.isEmpty()) {
            item { Text("Không có đánh giá $starFilter sao.", color = Color.Gray, fontSize = 12.sp) }
        }
        items(filtered.take(shown)) { r ->
            Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(12.dp).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stars(r.stars), color = Amber, fontSize = 14.sp)
                        Text(WaybillUiHelper.formatDateTime(r.ratedAt), fontSize = 11.sp, color = Color.Gray)
                    }
                    if (r.comment.isNullOrBlank()) {
                        Text("Không có nhận xét", fontSize = 13.sp, color = Color.Gray, fontStyle = FontStyle.Italic)
                    } else {
                        Text(r.comment, fontSize = 13.sp)
                    }
                }
            }
        }
        if (filtered.size > shown) {
            item {
                OutlinedButton(onClick = { shown += PAGE_SIZE }, modifier = Modifier.fillMaxWidth()) {
                    Text("Xem thêm (${filtered.size - shown} đánh giá)")
                }
            }
        }
    }
}

private fun stars(n: Int): String = "★".repeat(n.coerceIn(0, 5)) + "☆".repeat(5 - n.coerceIn(0, 5))
