package com.wagba.restaurants.menu;

import com.wagba.restaurants.menu.dto.ItemDetailResponse;
import com.wagba.restaurants.restaurant.RestaurantQueryService;
import com.wagba.restaurants.restaurant.Viewer;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Open to everyone. The same visibility rules as the public menu apply. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Menu (public)")
public class PublicItemController {

    private final RestaurantQueryService service;

    @GetMapping("/items/{id}")
    public ItemDetailResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.getItem(id, Viewer.from(jwt));
    }
}