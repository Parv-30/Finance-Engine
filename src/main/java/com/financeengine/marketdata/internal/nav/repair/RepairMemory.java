package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.util.List;
import java.util.Optional;

/**
 * What is remembered of a changed header, so that it never costs more than two model calls and a fix
 * the owner turned down is not proposed again.
 */
interface RepairMemory {

    Optional<Header> find(NavLayout layout, String headerLine);

    void save(NavLayout layout, String headerLine, Header header);

    /**
     * @param calls model calls made for the header
     * @param fault why the last reply could not be used; null if there is none
     * @param columns the column of each {@link Field} in a usable reply; empty if there is none
     * @param rejected whether the owner turned a fix down
     */
    record Header(int calls, String fault, List<Integer> columns, boolean rejected) {

        static final Header NEW = new Header(0, null, List.of(), false);
    }
}
