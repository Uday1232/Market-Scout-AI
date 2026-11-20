package com.marketscout.alert;

import com.marketscout.change.ChangeEvent;

public interface AlertOutbox {
    void enqueue(ChangeEvent changeEvent);
}
