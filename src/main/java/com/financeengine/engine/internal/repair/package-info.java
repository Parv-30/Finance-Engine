/**
 * Repair of dead steps (RFC 0007): a dead step is examined by its module's {@code StepRepair}, and
 * what that finds is recorded, retried or put to the owner. The engine never changes anything a
 * module owns except through an approved patch.
 */
package com.financeengine.engine.internal.repair;
