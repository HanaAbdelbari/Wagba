package com.wagba.restaurants.menu.dto;

import java.util.List;
import java.util.UUID;

/** The public view of one item with its option groups. */
public record ItemDetailResponse(
        UUID id,
        UUID restaurantId,
        UUID categoryId,
        String name,
        String description,
        long priceMinor,
        String currency,
        String imageUrl,
        boolean available,
        Integer version,
        List<MenuResponse.OptionGroupDto> optionGroups
) {
}