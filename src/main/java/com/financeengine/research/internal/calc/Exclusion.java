package com.financeengine.research.internal.calc;

/** Why a fund is not ranked. A fund that fits several is counted under the first. */
public enum Exclusion {
    SHORT_HISTORY, NOT_CURRENT, INCOMPLETE, PRICE_JUMP, SMALL_CATEGORY
}
