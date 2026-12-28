package com.wagba.orders.order;

import com.wagba.orders.common.PageResponse;
import com.wagba.orders.order.dto.AdminOrderResponse;
import com.wagba.orders.order.dto.AdminOrderSummaryResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** SuperAdmin only: the rule for /admin/** lives in SecurityConfig. */
@RestController
@RequestMapping("/admin/orders")
@RequiredArgsConstructor
@Tag(name = "Admin - Orders")
public class AdminOrderController {

    private final OrderQueryService queries;

    @GetMapping
    public PageResponse<AdminOrderSummaryResponse> search(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) UUID restaurantId,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) Long orderNumber,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queries.search(new AdminOrderFilter(status, restaurantId, customerId, orderNumber, from, to), page, size);
    }

    @GetMapping("/{id}")
    public AdminOrderResponse details(@PathVariable UUID id) {
        return queries.getForAdmin(id);
    }
}