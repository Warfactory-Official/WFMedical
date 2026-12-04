package com.wf.wfmedical.treatment.api.client;

import com.wf.wfmedical.body.trauma.TreatmentAction;
import com.wf.wfmedical.treatment.client.ClientTreatmentCache;

import javax.annotation.Nullable;

public record ActiveTreatment(TreatmentAction action, long startGameTime, int totalTicks) {

    /** The local player's running treatment; null => none. */
    @Nullable
    public static ActiveTreatment local() {
        return ClientTreatmentCache.view();
    }
}
