// SPDX-License-Identifier: BSD-3-Clause

package spectrum.devkit

/** A mistake in a source file, at [line] (from 1). The message reads `line 12: No such label or constant: loop`. */
class SourceError(val line: Int, val reason: String) : Exception("line $line: $reason")
