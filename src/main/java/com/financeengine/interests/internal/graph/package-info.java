/**
 * The Neo4j projection of topics, links and interests (RFC 0008, section 7). PostgreSQL stays the
 * source of truth: the graph is rewritten whole whenever it differs, and while it cannot be relied on
 * the paths are found in Java instead. The only package that uses {@code org.neo4j}.
 */
package com.financeengine.interests.internal.graph;
