/**
 * The resolution rules of references (PROJ-7 AC-7 to AC-13), shared by every check that resolves
 * references, so that the reference check and the link–node check (PROJ-8) resolve exactly alike
 * with the same parameters: {@code fragmentScope}, {@code internalUriPrefixes} and {@code
 * identifierRules}, the resolver over the lean index of PROJ-4's {@code GmlSnapshot} (PROJ-14), and
 * the rule under which a reference may appear unmasked in evidence. Not API: only the {@code Check}
 * classes are.
 */
@NullMarked
package org.openfitnessframework.off.checks.inspire.tn.resolution;

import org.jspecify.annotations.NullMarked;
