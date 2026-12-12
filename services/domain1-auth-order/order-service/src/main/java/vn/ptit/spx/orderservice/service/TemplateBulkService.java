package vn.ptit.spx.orderservice.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.CsvParser;
import vn.ptit.spx.orderservice.domain.LocationCatalog;
import vn.ptit.spx.orderservice.domain.ShippingFeeCalculator;
import vn.ptit.spx.orderservice.dto.CreateOrderRequest;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.entity.PackageTemplate;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.repository.PackageTemplateRepository;

import java.util.*;
import java.util.regex.Pattern;

/**
 * UC07: Mẫu kiện hàng & tạo đơn hàng loạt từ file CSV.
 * Toàn bộ file được kiểm tra trước; chỉ khi không còn dòng lỗi mới tạo đơn (tất cả hoặc không tạo đơn nào).
 */
@Service
public class TemplateBulkService {

    public static final int MAX_TEMPLATES_PER_SHOP = 20;
    public static final int MAX_BULK_ROWS = 200;
    private static final Pattern PHONE = Pattern.compile("^0\\d{9}$");

    /** Cột chuẩn của file mẫu (không phân biệt hoa thường). */
    public static final List<String> COLUMNS = List.of(
            "receiverName", "receiverPhone", "receiverAddress", "receiverDistrict", "itemName",
            "weightGram", "lengthCm", "widthCm", "heightCm", "codAmount", "note", "template");

    private final PackageTemplateRepository templateRepository;
    private final OrderService orderService;
    private final FeeConfigService feeConfigService;

    public TemplateBulkService(PackageTemplateRepository templateRepository, OrderService orderService,
                               FeeConfigService feeConfigService) {
        this.templateRepository = templateRepository;
        this.orderService = orderService;
        this.feeConfigService = feeConfigService;
    }

    // ------------------------------ Mẫu kiện hàng ------------------------------

    public List<TemplateDto> listTemplates(String customerCode) {
        return templateRepository.findByCustomerCodeOrderByNameAsc(customerCode).stream().map(TemplateDto::from).toList();
    }

    @Transactional
    public TemplateDto createTemplate(TemplateRequest req, String customerCode) {
        if (templateRepository.countByCustomerCode(customerCode) >= MAX_TEMPLATES_PER_SHOP) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mỗi Shop được lưu tối đa " + MAX_TEMPLATES_PER_SHOP + " mẫu kiện hàng", "ERR_TEMPLATE_LIMIT");
        }
        ensureUniqueName(customerCode, req.name(), null);
        PackageTemplate t = new PackageTemplate();
        t.setCustomerCode(customerCode);
        apply(t, req);
        return TemplateDto.from(templateRepository.save(t));
    }

    @Transactional
    public TemplateDto updateTemplate(Long id, TemplateRequest req, String customerCode) {
        PackageTemplate t = requireTemplate(id, customerCode);
        ensureUniqueName(customerCode, req.name(), id);
        apply(t, req);
        return TemplateDto.from(templateRepository.save(t));
    }

    @Transactional
    public Map<String, Object> deleteTemplate(Long id, String customerCode) {
        PackageTemplate t = requireTemplate(id, customerCode);
        templateRepository.delete(t);
        return Map.of("deleted", true, "id", id);
    }

    private void apply(PackageTemplate t, TemplateRequest req) {
        t.setName(req.name().trim());
        t.setItemName(req.itemName().trim());
        t.setWeightGram(req.weightGram());
        t.setLengthCm(req.lengthCm());
        t.setWidthCm(req.widthCm());
        t.setHeightCm(req.heightCm());
        t.setCodAmount(req.codAmount());
        t.setNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
    }

    private void ensureUniqueName(String customerCode, String name, Long selfId) {
        templateRepository.findByCustomerCodeAndNameIgnoreCase(customerCode, name.trim())
                .filter(existing -> !existing.getId().equals(selfId))
                .ifPresent(existing -> {
                    throw new ApiException(HttpStatus.CONFLICT,
                            "Tên mẫu kiện hàng \"" + name.trim() + "\" đã tồn tại", "ERR_TEMPLATE_NAME_EXISTS", "name");
                });
    }

    private PackageTemplate requireTemplate(Long id, String customerCode) {
        return templateRepository.findByIdAndCustomerCode(id, customerCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy mẫu kiện hàng #" + id, "ERR_TEMPLATE_NOT_FOUND"));
    }

    // ------------------------------ Tạo đơn từ CSV ------------------------------

    public static String sampleCsv() {
        return String.join(",", COLUMNS) + "\n"
                + "Nguyễn Thị Lan,0909888777,180 Võ Văn Ngân,TP. Thủ Đức,Áo sơ mi Linen,600,30,20,5,350000,Giao giờ hành chính,\n"
                + "\"Trần Văn Bình\",0912345678,\"25 Nguyễn Thị Thập, P. Tân Phú\",Quận 7,,,,,,0,Cho xem hàng,Hộp giày\n";
    }

    private record ParsedRow(int row, CreateOrderRequest request, String template) {}

    /** Kiểm tra toàn bộ file và (nếu không dryRun và không có lỗi) tạo tất cả đơn trong một giao dịch. */
    @Transactional
    public BulkOrderResult importCsv(BulkOrderRequest req, String customerCode, String customerName, String customerPhone) {
        boolean dryRun = Boolean.TRUE.equals(req.dryRun());
        LocationCatalog.resolveOrThrow(req.senderDistrict(), "senderDistrict");

        List<List<String>> rows = CsvParser.parse(req.csvContent());
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "File CSV không có dữ liệu", "ERR_BULK_EMPTY");
        }
        Map<String, Integer> index = new HashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            index.put(header.get(i).trim().toLowerCase(Locale.ROOT), i);
        }
        List<String> missing = new ArrayList<>();
        for (String required : List.of("receivername", "receiverphone", "receiveraddress", "receiverdistrict")) {
            if (!index.containsKey(required)) missing.add(required);
        }
        if (!missing.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Thiếu cột bắt buộc trong dòng tiêu đề: " + String.join(", ", missing), "ERR_BULK_HEADER");
        }

        Map<String, PackageTemplate> templates = new HashMap<>();
        templateRepository.findByCustomerCodeOrderByNameAsc(customerCode)
                .forEach(t -> templates.put(t.getName().toLowerCase(Locale.ROOT), t));

        List<BulkRowError> errors = new ArrayList<>();
        List<ParsedRow> parsed = new ArrayList<>();
        int dataRows = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> cells = rows.get(r);
            if (cells.stream().allMatch(String::isBlank)) continue;
            dataRows++;
            if (dataRows > MAX_BULK_ROWS) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "Mỗi lần chỉ tạo tối đa " + MAX_BULK_ROWS + " đơn", "ERR_BULK_TOO_MANY_ROWS");
            }
            int rowNo = r + 1; // số dòng trong file (dòng 1 là tiêu đề)
            ParsedRow p = parseRow(rowNo, cells, index, templates, req, errors);
            if (p != null) parsed.add(p);
        }
        if (dataRows == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "File CSV chỉ có dòng tiêu đề, chưa có đơn hàng nào", "ERR_BULK_EMPTY");
        }

        ShippingFeeCalculator.FeeRule rule = feeConfigService.currentRule();
        List<BulkRowPreview> preview = new ArrayList<>();
        for (ParsedRow p : parsed) {
            CreateOrderRequest o = p.request();
            long fee = ShippingFeeCalculator.calculate(o.senderDistrict(), o.receiverDistrict(), o.actualWeightGram(), null,
                    o.lengthCm(), o.widthCm(), o.heightCm(), rule).shippingFee();
            preview.add(new BulkRowPreview(p.row(), o.receiverName(), o.receiverPhone(), o.receiverDistrict(), o.itemName(),
                    o.actualWeightGram(), o.codAmount(), fee, p.template()));
        }
        long totalFee = preview.stream().mapToLong(BulkRowPreview::shippingFee).sum();
        long totalCod = preview.stream().mapToLong(BulkRowPreview::codAmount).sum();

        if (!errors.isEmpty() && !dryRun) {
            throw new BulkValidationException(new BulkOrderResult(false, dataRows, parsed.size(), errors, preview, totalFee, totalCod, List.of()));
        }
        List<OrderDto> created = new ArrayList<>();
        if (!dryRun) {
            for (ParsedRow p : parsed) {
                created.add(orderService.createOrder(p.request(), customerCode, customerName, customerPhone));
            }
        }
        return new BulkOrderResult(dryRun, dataRows, parsed.size(), errors, preview, totalFee, totalCod, created);
    }

    private ParsedRow parseRow(int rowNo, List<String> cells, Map<String, Integer> index,
                               Map<String, PackageTemplate> templates, BulkOrderRequest req, List<BulkRowError> errors) {
        int before = errors.size();
        String templateName = cell(cells, index, "template");
        PackageTemplate tpl = null;
        if (!templateName.isBlank()) {
            tpl = templates.get(templateName.toLowerCase(Locale.ROOT));
            if (tpl == null) errors.add(new BulkRowError(rowNo, "template", "Không tìm thấy mẫu kiện hàng \"" + templateName + "\""));
        }

        String receiverName = cell(cells, index, "receivername");
        String receiverPhone = cell(cells, index, "receiverphone").replaceAll("[\\s.]", "");
        String receiverAddress = cell(cells, index, "receiveraddress");
        String receiverDistrict = cell(cells, index, "receiverdistrict");
        String itemName = firstNonBlank(cell(cells, index, "itemname"), tpl == null ? "" : tpl.getItemName());

        if (receiverName.isBlank()) errors.add(new BulkRowError(rowNo, "receiverName", "Thiếu tên người nhận"));
        if (!PHONE.matcher(receiverPhone).matches()) errors.add(new BulkRowError(rowNo, "receiverPhone", "Số điện thoại phải gồm 10 chữ số, bắt đầu bằng 0"));
        if (receiverAddress.isBlank()) errors.add(new BulkRowError(rowNo, "receiverAddress", "Thiếu địa chỉ giao hàng"));
        String resolvedDistrict = null;
        if (receiverDistrict.isBlank()) {
            errors.add(new BulkRowError(rowNo, "receiverDistrict", "Thiếu Quận/Huyện giao hàng"));
        } else {
            try {
                resolvedDistrict = LocationCatalog.resolveOrThrow(receiverDistrict, "receiverDistrict").district();
            } catch (ApiException ex) {
                errors.add(new BulkRowError(rowNo, "receiverDistrict", "Khu vực \"" + receiverDistrict + "\" chưa được hỗ trợ"));
            }
        }
        if (itemName.isBlank()) errors.add(new BulkRowError(rowNo, "itemName", "Thiếu tên hàng hóa (hoặc chọn cột template)"));

        Integer weight = parseNumber(rowNo, "weightGram", cell(cells, index, "weightgram"), tpl == null ? null : tpl.getWeightGram().doubleValue(), 1, 50_000, errors);
        Integer length = parseNumber(rowNo, "lengthCm", cell(cells, index, "lengthcm"), tpl == null ? 10.0 : tpl.getLengthCm(), 1, 200, errors);
        Integer width = parseNumber(rowNo, "widthCm", cell(cells, index, "widthcm"), tpl == null ? 10.0 : tpl.getWidthCm(), 1, 200, errors);
        Integer height = parseNumber(rowNo, "heightCm", cell(cells, index, "heightcm"), tpl == null ? 10.0 : tpl.getHeightCm(), 1, 200, errors);
        Integer cod = parseNumber(rowNo, "codAmount", cell(cells, index, "codamount"),
                tpl == null || tpl.getCodAmount() == null ? 0.0 : tpl.getCodAmount().doubleValue(), 0, 50_000_000, errors);
        if (weight == null && cell(cells, index, "weightgram").isBlank() && tpl == null) {
            errors.add(new BulkRowError(rowNo, "weightGram", "Thiếu khối lượng (gram)"));
        }

        if (errors.size() > before) return null;
        String note = firstNonBlank(cell(cells, index, "note"), tpl == null || tpl.getNote() == null ? "" : tpl.getNote());
        CreateOrderRequest request = new CreateOrderRequest(
                req.senderName(), req.senderPhone(), req.senderAddress().trim(), req.senderDistrict(),
                receiverName, receiverPhone, receiverAddress, resolvedDistrict, itemName,
                weight, null, null, length.doubleValue(), width.doubleValue(), height.doubleValue(),
                cod.longValue(), note.isBlank() ? null : note);
        return new ParsedRow(rowNo, request, tpl == null ? null : tpl.getName());
    }

    private static Integer parseNumber(int row, String field, String raw, Double fallback, long min, long max, List<BulkRowError> errors) {
        String v = raw == null ? "" : raw.replaceAll("[\\s.,đ]", "");
        if (v.isBlank()) {
            return fallback == null ? null : (int) Math.round(fallback);
        }
        try {
            long n = Long.parseLong(v);
            if (n < min || n > max) {
                errors.add(new BulkRowError(row, field, "Giá trị phải từ " + min + " đến " + max));
                return null;
            }
            return (int) n;
        } catch (NumberFormatException ex) {
            errors.add(new BulkRowError(row, field, "\"" + raw + "\" không phải số hợp lệ"));
            return null;
        }
    }

    private static String cell(List<String> cells, Map<String, Integer> index, String key) {
        Integer i = index.get(key);
        return i == null || i >= cells.size() || cells.get(i) == null ? "" : cells.get(i).trim();
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a.trim() : (b == null ? "" : b.trim());
    }

    /** File có dòng lỗi: trả 400 kèm danh sách lỗi theo dòng, không tạo đơn nào. */
    public static class BulkValidationException extends RuntimeException {
        private final BulkOrderResult result;

        public BulkValidationException(BulkOrderResult result) {
            super("File CSV có " + result.errors().size() + " lỗi, chưa tạo đơn nào. Vui lòng sửa và tải lại.");
            this.result = result;
        }

        public BulkOrderResult getResult() { return result; }
    }
}
