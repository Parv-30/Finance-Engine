package com.financeengine.marketdata.internal.price;

/** Nothing is read from the file. The message never carries the file's own text. */
class PriceFileRejectedException extends RuntimeException {

    PriceFileRejectedException(String message) {
        super(message);
    }
}
