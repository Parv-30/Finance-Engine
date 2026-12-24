package com.financeengine.filings.api;

/**
 * QUEUED and READ are unfinished. HELD made a statement, COMPARED was only compared with an accepted
 * XBRL or sheet statement, UNCHANGED found its statement stored already, NOTHING read no figure and
 * FAILED could not read the file.
 */
public enum ReadStatus {
    QUEUED, READ, HELD, COMPARED, UNCHANGED, NOTHING, FAILED
}
