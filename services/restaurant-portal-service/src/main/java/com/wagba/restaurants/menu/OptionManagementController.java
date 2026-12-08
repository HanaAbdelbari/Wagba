package com.wagba.restaurants.menu;

import com.wagba.restaurants.menu.dto.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Option groups and options for restaurant owners. Ownership is checked in OptionService. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Option groups and options")
public class OptionManagementController {

    private final OptionService service;

    @PostMapping("/items/{itemId}/option-groups")
    @ResponseStatus(HttpStatus.CREATED)
    public OptionGroupResponse createGroup(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID itemId,
                                           @Valid @RequestBody CreateOptionGroupRequest request) {
        return service.createGroup(userId(jwt), itemId, request);
    }

    @PatchMapping("/option-groups/{id}")
    public OptionGroupResponse updateGroup(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                           @Valid @RequestBody UpdateOptionGroupRequest request) {
        return service.updateGroup(userId(jwt), id, request);
    }

    @DeleteMapping("/option-groups/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveGroup(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.archiveGroup(userId(jwt), id);
    }

    @PostMapping("/option-groups/{groupId}/options")
    @ResponseStatus(HttpStatus.CREATED)
    public OptionResponse createOption(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID groupId,
                                       @Valid @RequestBody CreateOptionRequest request) {
        return service.createOption(userId(jwt), groupId, request);
    }

    @PatchMapping("/options/{id}")
    public OptionResponse updateOption(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                       @Valid @RequestBody UpdateOptionRequest request) {
        return service.updateOption(userId(jwt), id, request);
    }

    @DeleteMapping("/options/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveOption(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.archiveOption(userId(jwt), id);
    }

    // the owner id always comes from the token, never from the URL or the body
    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}