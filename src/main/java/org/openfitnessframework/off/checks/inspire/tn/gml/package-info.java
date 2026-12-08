/**
 * Shared GML reading for the checks (PROJ-4, PROJ-14): the files of a snapshot, hardened streaming
 * parsing with fixed limits, in two passes: the first gives file outcomes, reading problems and a
 * lean index of objects by hashed {@code gml:id} and identifier; the second hands on the objects,
 * identifiers, references and void properties of a file as they are read, references classified but
 * never resolved.
 *
 * <p>Entry point is {@link org.openfitnessframework.off.checks.inspire.tn.gml.GmlReader}; its
 * result is a {@link org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot}. The reader
 * reports what it finds; each check's definition decides what a reading problem, a reference form,
 * a duplicate or a void value means for its result.
 */
@NullMarked
package org.openfitnessframework.off.checks.inspire.tn.gml;

import org.jspecify.annotations.NullMarked;
