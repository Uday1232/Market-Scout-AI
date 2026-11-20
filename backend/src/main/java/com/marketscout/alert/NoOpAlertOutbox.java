package com.marketscout.alert;

import com.marketscout.change.ChangeEvent;
import org.springframework.stereotype.Component;

@Component
public class NoOpAlertOutbox implements AlertOutbox {
    @Override
    public void enqueue(ChangeEvent changeEvent) {
        // No-op stub for Phase 6; Phase 9 implements encrypted webhook queue
    }
}
