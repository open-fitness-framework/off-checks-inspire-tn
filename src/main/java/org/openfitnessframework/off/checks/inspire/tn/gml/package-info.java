/**
 * Shared GML reading for the checks (PROJ-4): the files of a snapshot, hardened streaming parsing
 * with fixed limits, an index of objects by {@code gml:id} and identifier, and the references and
 * void properties of the data, classified but never resolved.
 *
 * <p>Entry point is {@link org.openfitnessframework.off.checks.inspire.tn.gml.GmlReader}; its
 * result is a {@link org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot}. The reader
 * reports what it finds; each check's definition decides what a reading problem, a reference form,
 * a duplicate or a void value means for its result.
 */
@NullMarked
package org.openfitnessframework.off.checks.inspire.tn.gml;

import org.jspecify.annotations.NullMarked;
