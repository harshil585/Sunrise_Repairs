package com.sunriserepairs.entity;

import java.util.Arrays;
import java.util.stream.Collectors;

public enum ServiceType {
    AC,
    FRIDGE,
    WASHING_MACHINE,
    GEYSER;

    public static String supportedValues() {
        return Arrays.stream(values())
                .map(Enum::name)
                .collect(Collectors.joining(", "));
    }
}
