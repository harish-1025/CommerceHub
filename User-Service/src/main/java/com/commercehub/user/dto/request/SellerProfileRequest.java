package com.commercehub.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SellerProfileRequest(
        @NotBlank @Size(max = 100) String displayName,
        @Size(max = 500) String description) {
}
