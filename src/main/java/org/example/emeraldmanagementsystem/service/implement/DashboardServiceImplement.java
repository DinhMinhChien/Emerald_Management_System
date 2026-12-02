package org.example.emeraldmanagementsystem.service.implement;

import lombok.RequiredArgsConstructor;
import org.example.emeraldmanagementsystem.common.enums.ApartmentStatus;
import org.example.emeraldmanagementsystem.common.enums.IncidentStatus;
import org.example.emeraldmanagementsystem.common.enums.InvoiceStatus;
import org.example.emeraldmanagementsystem.dto.response.DashboardResponse;
import org.example.emeraldmanagementsystem.entity.Apartment;
import org.example.emeraldmanagementsystem.entity.BillingPeriod;
import org.example.emeraldmanagementsystem.entity.Incident;
import org.example.emeraldmanagementsystem.entity.Invoice;
import org.example.emeraldmanagementsystem.repository.ApartmentRepository;
import org.example.emeraldmanagementsystem.repository.BillingPeriodRepository;
import org.example.emeraldmanagementsystem.repository.IncidentRepository;
import org.example.emeraldmanagementsystem.repository.InvoiceRepository;
import org.example.emeraldmanagementsystem.service.DashboardService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class DashboardServiceImplement implements DashboardService {
    private final ApartmentRepository apartmentRepository;
    private final BillingPeriodRepository billingPeriodRepository;
    private final IncidentRepository incidentRepository;
    private final InvoiceRepository invoiceRepository;

    @Override
    @Transactional(readOnly = true)
    public DashboardResponse getDashboard() {
        // 1. Thống kê tình trạng lấp đầy căn hộ
        long totalApartments = apartmentRepository.countByDeletedFalse(); // Tổng số căn hộ đang hoạt động
        long occupiedApartments = apartmentRepository.countByDeletedFalseAndStatus(ApartmentStatus.OCCUPIED); // Số căn hộ đang có người ở

        // 2. Lấy kỳ thanh toán mới nhất và ngày hiện tại làm mốc so sánh
        BillingPeriod currentPeriod = billingPeriodRepository
                .findFirstByDeletedFalseOrderByCreatedAtDesc()
                .orElse(null);
        LocalDate today = LocalDate.now();

        // Khởi tạo giá trị mặc định cho các chỉ số tài chính trong kỳ
        long collectedAmount = 0;
        long periodTotalAmount = 0;
        long overdueApartments = 0;
        long pendingInvoices = 0;
        long overdueInvoices = 0;
        DashboardResponse.Period period = null;

        // 3. Nếu có kỳ thanh toán hiện tại, tính toán doanh thu và trạng thái hóa đơn
        if (currentPeriod != null) {
            period = new DashboardResponse.Period(
                    currentPeriod.getId(),
                    currentPeriod.getYear(),
                    currentPeriod.getMonth()
            );
            // Tổng tiền các hóa đơn đã thanh toán (PAID)
            collectedAmount = amountOrZero(
                    invoiceRepository.sumAmountByPeriodAndStatus(currentPeriod.getId(), InvoiceStatus.PAID)
            );
            // Tổng tiền toàn bộ hóa đơn hợp lệ trong kỳ (bỏ qua hóa đơn đã hủy - VOID)
            periodTotalAmount = amountOrZero(
                    invoiceRepository.sumAmountByPeriodExcludingStatus(currentPeriod.getId(), InvoiceStatus.VOID)
            );
            // Số căn hộ đang có hóa đơn chưa thanh toán (PENDING) và đã quá hạn
            overdueApartments = invoiceRepository.countOverdueApartments(
                    currentPeriod.getId(),
                    InvoiceStatus.PENDING,
                    today
            );
            // Số hóa đơn chưa thanh toán nhưng vẫn còn hạn (dueDate >= today)
            pendingInvoices = invoiceRepository.countByDeletedFalseAndPeriodIdAndStatusAndDueDateGreaterThanEqual(
                    currentPeriod.getId(),
                    InvoiceStatus.PENDING,
                    today
            );
            // Số hóa đơn chưa thanh toán và đã quá hạn (dueDate < today)
            overdueInvoices = invoiceRepository.countByDeletedFalseAndPeriodIdAndStatusAndDueDateBefore(
                    currentPeriod.getId(),
                    InvoiceStatus.PENDING,
                    today
            );
        }

        // 4. Thống kê số lượng sự cố đang xử lý theo từng trạng thái
        long newIncidents = incidentRepository.countByDeletedFalseAndStatus(IncidentStatus.NEW); // Mới báo cáo
        long acknowledgedIncidents = incidentRepository.countByDeletedFalseAndStatus(IncidentStatus.ACKNOWLEDGED); // Đã tiếp nhận
        long inProgressIncidents = incidentRepository.countByDeletedFalseAndStatus(IncidentStatus.IN_PROGRESS); // Đang xử lý

        // Lấy danh sách 3 sự cố và 6 hóa đơn mới nhất
        List<Incident> latestIncidents = incidentRepository.findTop3ByDeletedFalseOrderByCreatedAtDesc();
        List<Invoice> recentInvoices = invoiceRepository.findTop6ByDeletedFalseOrderByCreatedAtDesc();

        // 5. Gom nhóm apartmentId từ 2 danh sách trên để truy vấn DB một lần duy nhất (tránh lỗi N+1 query)
        Map<String, Apartment> apartmentsById = findApartmentsById(
                latestIncidents.stream().map(Incident::getApartmentId)
                        .toList(),
                recentInvoices.stream().map(Invoice::getApartmentId)
                        .toList()
        );

        // 6. Đóng gói toàn bộ dữ liệu thống kê và trả về DTO
        return new DashboardResponse(
                period,
                // Tỷ lệ lấp đầy căn hộ
                new DashboardResponse.Occupancy(
                        occupiedApartments,
                        totalApartments,
                        percentage(occupiedApartments, totalApartments)
                ),
                // Tiến độ thu tiền trong kỳ
                new DashboardResponse.Collection(
                        collectedAmount,
                        periodTotalAmount,
                        percentage(collectedAmount, periodTotalAmount)
                ),
                overdueApartments,
                // Tổng hợp số lượng sự cố chưa hoàn thành
                new DashboardResponse.IncidentSummary(
                        newIncidents + acknowledgedIncidents + inProgressIncidents,
                        newIncidents,
                        acknowledgedIncidents,
                        inProgressIncidents
                ),
                // Các đầu việc cần ưu tiên xử lý
                new DashboardResponse.Todo(pendingInvoices, overdueInvoices, newIncidents),
                // Ánh xạ sang DTO hiển thị kèm thông tin căn hộ từ Map đã lấy ở bước 5
                latestIncidents.stream()
                        .map(incident -> toLatestIncident(incident, apartmentsById))
                        .toList(),
                recentInvoices.stream()
                        .map(invoice -> toRecentInvoice(invoice, apartmentsById, today))
                        .toList()
        );
    }

    private Map<String, Apartment> findApartmentsById(
            List<String> incidentApartmentIds,
            List<String> invoiceApartmentIds
    ) {
        List<String> apartmentIds = Stream
                .concat(incidentApartmentIds.stream(), invoiceApartmentIds.stream())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (apartmentIds.isEmpty()) {
            return Map.of();
        }

        return apartmentRepository.findAllById(apartmentIds).stream()
                .collect(Collectors.toMap(Apartment::getId, Function.identity()));
    }

    private DashboardResponse.LatestIncident toLatestIncident(
            Incident incident,
            Map<String, Apartment> apartmentsById
    ) {
        Apartment apartment = apartmentsById.get(incident.getApartmentId());
        return new DashboardResponse.LatestIncident(
                incident.getId(),
                incident.getTitle(),
                incident.getArea(),
                apartment == null ? null : apartment.getCode(),
                incident.getStatus() == null ? null : incident.getStatus().name(),
                incident.getCreatedAt()
        );
    }

    private DashboardResponse.RecentInvoice toRecentInvoice(
            Invoice invoice,
            Map<String, Apartment> apartmentsById,
            LocalDate today
    ) {
        Apartment apartment = apartmentsById.get(invoice.getApartmentId());
        String displayStatus = invoice.getStatus().name();
        if (invoice.getStatus() == InvoiceStatus.PENDING
                && invoice.getDueDate() != null
                && invoice.getDueDate().isBefore(today)) {
            displayStatus = "OVERDUE";
        }
        return new DashboardResponse.RecentInvoice(
                invoice.getId(),
                apartment == null ? null : apartment.getCode(),
                invoice.getRecipientName(),
                invoice.getTotalAmount(),
                displayStatus,
                invoice.getDueDate()
        );
    }

    private long amountOrZero(Long amount) {
        return amount == null ? 0 : amount;
    }

    private double percentage(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        BigDecimal value = BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO)
                .min(BigDecimal.valueOf(100));
        return value.doubleValue();
    }
}
