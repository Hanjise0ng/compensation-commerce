package com.han.commerce.order.infrastructure.generator;

import com.han.commerce.common.application.port.ClockHolder;
import com.han.commerce.order.application.placement.port.OrderNoGenerator;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

@Component
public class RandomOrderNoGenerator implements OrderNoGenerator {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final int RANDOM_BYTES = 10;

    private final SecureRandom random = new SecureRandom();
    private final ClockHolder clockHolder;

    public RandomOrderNoGenerator(ClockHolder clockHolder) {
        this.clockHolder = clockHolder;
    }

    @Override
    public String generate() {
        byte[] bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        return "ORD-" + clockHolder.now().format(DATE) + "-" + HEX.formatHex(bytes);
    }

}