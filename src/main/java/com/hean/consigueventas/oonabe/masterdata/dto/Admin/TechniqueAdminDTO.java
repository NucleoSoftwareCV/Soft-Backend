package com.hean.consigueventas.oonabe.masterdata.dto.Admin;

import jakarta.validation.constraints.NotBlank;

public record TechniqueAdminDTO(
        Long id,
        @NotBlank(message = "El nombre es obligatorio")
        String name,
        boolean active
) {
}