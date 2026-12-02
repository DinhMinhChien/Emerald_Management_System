package org.example.emeraldmanagementsystem.dto.response;

import java.util.List;

public record MonthlyInvoiceSummaryResponse(
        int year,
        List<Month> months
) {
    public record Month(
            int month,
            long total,
            long paid,
            long pending,
            long overdue,
            double collectionRate
    ) {
    }
}
