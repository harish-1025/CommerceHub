package com.commercehub.user.dto.response;

import com.commercehub.user.entity.Address;

public record AddressResponse(Long id, String line1, String line2, String city,
            String region, String postalCode, String countryCode) {
    public static AddressResponse from(Address value) {
        return new AddressResponse(value.getId(), value.getLine1(),
                value.getLine2(),
                value.getCity(),
                value.getRegion(),
                value.getPostalCode(),
                value.getCountryCode());
    }
}
