package vn.ptit.spx.geocoding.provider;

import vn.ptit.spx.geocoding.domain.DistanceMatrixResult;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.domain.RouteResult;

import java.util.List;

/** Hợp đồng kết nối dịch vụ định tuyến đường bộ thực tế (mặc định OSRM / OpenStreetMap). */
public interface RoutingProvider {

    String name();

    /** Định tuyến qua danh sách điểm theo thứ tự cho trước, trả về khoảng cách, thời gian và tuyến đường thật. */
    RouteResult route(List<LatLng> waypoints);

    /** Tính ma trận khoảng cách và thời gian chạy xe N x N (bất đối xứng theo đường một chiều). */
    DistanceMatrixResult matrix(List<LatLng> points);

    class RoutingUnavailableException extends RuntimeException {
        public RoutingUnavailableException(String message) {
            super(message);
        }

        public RoutingUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
