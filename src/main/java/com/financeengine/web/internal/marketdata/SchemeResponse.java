package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.Scheme;

record SchemeResponse(int schemeCode, String name, String plan, String option, String isinGrowth) {

    static SchemeResponse of(Scheme scheme) {
        return new SchemeResponse(scheme.schemeCode(), scheme.name(), scheme.plan(), scheme.option(),
                scheme.isinGrowth());
    }
}
