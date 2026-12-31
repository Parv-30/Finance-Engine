package com.financeengine.web.internal.repairs;

import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.Repairs;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Records what it was asked; fails with {@code failure} once that is set. */
class StandInRepairs implements Repairs {

    final List<String> received = new ArrayList<>();
    List<Repair> stored = List.of();
    RuntimeException failure;

    @Override
    public List<Repair> repairs(int limit) {
        record("list " + limit);
        return stored;
    }

    @Override
    public void approve(UUID id) {
        record("approve " + id);
    }

    @Override
    public void reject(UUID id) {
        record("reject " + id);
    }

    private void record(String call) {
        received.add(call);
        if (failure != null) {
            throw failure;
        }
    }
}
