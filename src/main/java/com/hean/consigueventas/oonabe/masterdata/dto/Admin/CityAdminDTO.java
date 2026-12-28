package com.hean.consigueventas.oonabe.masterdata.dto.Admin;

import jakarta.validation.constraints.NotBlank;

public record CityAdminDTO (
        Long id,
        @NotBlank(message = "El nombre es obligatorio")
        String name,
        String province,
        String countryCode,
        boolean active
) {
}
