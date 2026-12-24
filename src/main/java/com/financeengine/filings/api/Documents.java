package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * The documents of the companies. An unknown company throws {@link CompanyNotFoundException}, an
 * unknown document {@link DocumentNotFoundException} and a value that is not acceptable
 * {@link InvalidDocumentException}.
 */
public interface Documents {

    /** Oldest first, at most {@code limit}. */
    List<DocumentRecord> documents(UUID companyId, int limit);

    /** @throws DocumentConflictException if the address cannot be changed */
    DocumentRecord update(UUID id, DocumentUpdate update);

    /**
     * Lists a document by its own address, for pages whose links the scraper cannot see. The host
     * must be one of the company's site entry. An address already listed is returned as it is.
     */
    DocumentRecord addAddress(UUID companyId, String url);

    /** @throws DocumentConflictException if the file is not stored yet */
    DocumentContent content(UUID id);

    /**
     * Stores the files in the inbox whose names start with the ISIN of a company. The files are
     * left where they are.
     */
    InboxReport scanInbox();
}
