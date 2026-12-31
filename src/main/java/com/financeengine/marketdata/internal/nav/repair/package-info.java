/**
 * Repair of the daily NAV collection (RFC 0007). Writes nothing until the owner approves. The only
 * thing that can be changed is how a file with a new layout is read, as a reading profile. The model
 * is asked at most which column is which, and is sent nothing but lines of the public file.
 */
package com.financeengine.marketdata.internal.nav.repair;
