package org.openfitnessframework.off.checks.inspire.tn.gml;

/** The events of one file for a further receiver of a reading pass, and how the file ended. */
public interface FilePass extends HardenedXml.Events {

  /**
   * Reading the file ended.
   *
   * @param outcome the file's outcome
   */
  void ended(FileOutcome outcome);
}
