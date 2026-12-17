package com.wagba.orders.order;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

final class Paging {

    private Paging() {
    }

    /** Newest first. The id breaks ties, so two pages never overlap or skip a row. */
    //إضافة id كـ tie-breaker بتخلي ترتيب النتائج deterministic، وبالتالي تقلل احتمالية تكرار أو تخطي records بسبب تساوي "createdAt"
    static Pageable newestFirst(int page, int size, int maxSize) {
        return PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), maxSize),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
    }
}