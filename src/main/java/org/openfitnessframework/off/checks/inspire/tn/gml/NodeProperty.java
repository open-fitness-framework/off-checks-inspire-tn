package org.openfitnessframework.off.checks.inspire.tn.gml;

import org.jspecify.annotations.Nullable;

/**
 * A node property of a link ({@code net:startNode} or {@code net:endNode}) as found by a {@link
 * GeometryReader}.
 *
 * @param line the 1-based line of its start tag
 * @param column the 1-based column of its start tag
 * @param href its {@code xlink:href} exactly as written, or {@code null}
 * @param isVoid whether it is void by PROJ-4's rule ({@code xsi:nil="true"}, or empty with a {@code
 *     nilReason})
 * @param prefix the element's prefix in the document ({@code ""} for none)
 */
public record NodeProperty(
    int line, int column, @Nullable String href, boolean isVoid, String prefix) {}
