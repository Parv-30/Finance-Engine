/**
 * Starting runs, and claiming, executing, completing, failing and recovering their steps
 * (ADR 0008). A step is changed only by the holder of its current lease token, or by recovery once
 * that lease has expired, and everything a completion applies is committed in one transaction.
 */
package com.financeengine.engine.internal.run;
