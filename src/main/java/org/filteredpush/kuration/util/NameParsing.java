/**
 * NameParsing.java
 *
 * Copyright 2026 President and Fellows of Harvard College
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.filteredpush.kuration.util;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.gbif.nameparser.NameParserGBIF;
import org.gbif.nameparser.api.NameType;
import org.gbif.nameparser.api.ParsedName;
import org.gbif.nameparser.api.UnparsableNameException;

/**
 * Local parsing of scientific names with the GBIF name parser, through one shared parser instance
 * (the parser keeps a thread pool, so it should not be created for each name).
 *
 * @author Paul J. Morris
 */
public class NameParsing {

	private static final Log logger = LogFactory.getLog(NameParsing.class);

	private static final NameParserGBIF parser = new NameParserGBIF();

	private NameParsing() { }

	/**
	 * Parse a scientific name.
	 *
	 * @param name the name to parse, may include authorship
	 * @return the parsed name, or null if the name is empty, could not be parsed, or is not a
	 *   scientific name (e.g. a hybrid formula or an informal name).
	 */
	public static ParsedName parse(String name) {
		if (name == null || name.trim().length() == 0) {
			return null;
		}
		try {
			ParsedName result = parser.parse(name.trim());
			if (result != null && result.getType() == NameType.NO_NAME) {
				return null;
			}
			return result;
		} catch (UnparsableNameException e) {
			logger.debug(e.getMessage());
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			logger.debug(e.getMessage());
			return null;
		}
	}

	/**
	 * Test whether a name is a hybrid formula.
	 *
	 * @param name the name to parse
	 * @return true if the parser recognized the name as a hybrid formula
	 */
	public static boolean isHybridFormula(String name) {
		if (name == null || name.trim().length() == 0) {
			return false;
		}
		try {
			ParsedName result = parser.parse(name.trim());
			return result != null && result.getType() == NameType.HYBRID_FORMULA;
		} catch (UnparsableNameException e) {
			return e.getType() == NameType.HYBRID_FORMULA;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * @param parsed a parsed name
	 * @return the generic name of a parsed name, or its uninomial if it has no generic name
	 */
	public static String genusOrAbove(ParsedName parsed) {
		if (parsed == null) {
			return null;
		}
		if (parsed.getGenus() != null) {
			return parsed.getGenus();
		}
		return parsed.getUninomial();
	}

	/**
	 * @param parsed a parsed name
	 * @return the canonical name without authorship, or null for a null parse
	 */
	public static String canonical(ParsedName parsed) {
		if (parsed == null) {
			return null;
		}
		return parsed.canonicalNameWithoutAuthorship();
	}
}
