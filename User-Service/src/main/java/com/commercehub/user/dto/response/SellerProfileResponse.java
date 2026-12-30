package com.commercehub.user.dto.response;

import com.commercehub.user.entity.SellerProfile;

public record SellerProfileResponse(Long id, String displayName, String description) {
    public static SellerProfileResponse from(SellerProfile value) {
        return new SellerProfileResponse(value.getId(), value.getDisplayName(),
                value.getDescription());
    }
}
