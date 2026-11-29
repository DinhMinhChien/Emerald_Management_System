package org.example.emeraldmanagementsystem.dto.request;

import jakarta.validation.constraints.NotNull;
import org.example.emeraldmanagementsystem.common.enums.VoidReason;

public record InvoiceVoidRequest(
        @NotNull VoidReason reason,
        String note
) {
}
