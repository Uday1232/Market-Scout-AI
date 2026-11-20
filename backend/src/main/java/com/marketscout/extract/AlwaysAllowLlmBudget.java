package com.marketscout.extract;

import org.springframework.stereotype.Component;

@Component
public class AlwaysAllowLlmBudget implements LlmBudget {
    @Override
    public boolean tryConsume() {
        return true;
    }
}
