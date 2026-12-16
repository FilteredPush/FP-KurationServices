/**
 * GNISupportingService.java
 *
 * Copyright 2013-2026 President and Fellows of Harvard College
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
package org.filteredpush.kuration.services.sciname;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.util.CurationException;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

/**
 * Access to the Global Names services: the GNverifier name verification service
 * (https://verifier.globalnames.org/, API v1), which replaces the retired Global Names
 * Index and Global Names Resolver, and the GNparser name parsing service
 * (https://parser.globalnames.org/, API v1).
 *
 * GNverifier matches a name string against the names in many data sources, exactly or fuzzily
 * (on the canonical form of the name, which takes the place of the lexical groups of the
 * Global Names Index), and reports the best match, or all matches, optionally limited to
 * a list of data sources.
 *
 * @author Lei Dou
 * @author Paul J. Morris
 */
public class GNISupportingService {

	private static final Log logger = LogFactory.getLog(GNISupportingService.class);

	/** Base URL of the GNverifier API. */
	public static final String GN_VERIFIER_URL = "https://verifier.globalnames.org/api/v1/";
	/** Base URL of the GNparser API. */
	public static final String GN_PARSER_URL = "https://parser.globalnames.org/api/v1/";

	/** GNverifier data source id for the Catalogue of Life. */
	public static final int DATA_SOURCE_COL = 1;
	/** GNverifier data source id for Index Fungorum. */
	public static final int DATA_SOURCE_INDEX_FUNGORUM = 5;
	/** GNverifier data source id for WoRMS. */
	public static final int DATA_SOURCE_WORMS = 9;
	/** GNverifier data source id for the GBIF Backbone Taxonomy. */
	public static final int DATA_SOURCE_GBIF_BACKBONE = 11;
	/** GNverifier data source id for IPNI. */
	public static final int DATA_SOURCE_IPNI = 167;

	/** GNverifier match type for an exact match on the canonical form of the name. */
	public static final String MATCH_EXACT = "Exact";
	/** GNverifier match type for a fuzzy match on the canonical form of the name. */
	public static final String MATCH_FUZZY = "Fuzzy";
	/** GNverifier match type when no name was matched. */
	public static final String MATCH_NONE = "NoMatch";

	private static final String USER_AGENT = "FP-KurationServices/2.0 (+https://github.com/FilteredPush/FP-KurationServices)";
	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private static final HttpClient httpClient = HttpClient.newBuilder()
			.connectTimeout(TIMEOUT)
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	/** Cache of data source titles (and short titles), lower case, to their ids. */
	private static Map<String,String> dataSourceIds = null;

	/**
	 * One match of a name string against a data source, as reported by GNverifier.
	 */
	public static class Verification {
		private final String matchType;
		private final int dataSourceId;
		private final String dataSourceTitle;
		private final String recordId;
		private final String outlink;
		private final String matchedName;
		private final String matchedCanonical;
		private final String matchedCanonicalSimple;
		private final String currentName;
		private final String currentCanonical;
		private final String taxonomicStatus;
		private final boolean synonym;
		private final int editDistance;
		private final String classificationPath;
		private final String classificationRanks;

		Verification(String nameMatchType, JSONObject result) {
			String resultMatchType = value(result, "matchType");
			this.matchType = resultMatchType.length() > 0 ? resultMatchType : nameMatchType;
			this.dataSourceId = intValue(result, "dataSourceId");
			this.dataSourceTitle = value(result, "dataSourceTitleShort");
			this.recordId = value(result, "recordId");
			this.outlink = value(result, "outlink");
			this.matchedName = value(result, "matchedName");
			this.matchedCanonical = value(result, "matchedCanonicalFull");
			this.matchedCanonicalSimple = value(result, "matchedCanonicalSimple");
			this.currentName = value(result, "currentName");
			this.currentCanonical = value(result, "currentCanonicalFull");
			this.taxonomicStatus = value(result, "taxonomicStatus");
			this.synonym = Boolean.parseBoolean(value(result, "isSynonym"));
			this.editDistance = intValue(result, "editDistance");
			this.classificationPath = value(result, "classificationPath");
			this.classificationRanks = value(result, "classificationRanks");
		}

		/** @return the GNverifier match type, e.g. Exact, Fuzzy, PartialExact, PartialFuzzy. */
		public String getMatchType() { return matchType; }
		/** @return the GNverifier id of the data source. */
		public int getDataSourceId() { return dataSourceId; }
		/** @return the short title of the data source. */
		public String getDataSourceTitle() { return dataSourceTitle; }
		/** @return the identifier of the record in the data source. */
		public String getRecordId() { return recordId; }
		/** @return a link to the record in the data source, may be empty. */
		public String getOutlink() { return outlink; }
		/** @return the matched name with its authorship. */
		public String getMatchedName() { return matchedName; }
		/** @return the canonical form of the matched name, with rank markers. */
		public String getMatchedCanonical() { return matchedCanonical; }
		/** @return the canonical form of the matched name, without rank markers. */
		public String getMatchedCanonicalSimple() { return matchedCanonicalSimple; }
		/** @return the name currently used for the taxon in the data source, with its authorship. */
		public String getCurrentName() { return currentName; }
		/** @return the canonical form of the current name. */
		public String getCurrentCanonical() { return currentCanonical; }
		/** @return the taxonomic status of the matched name in the data source. */
		public String getTaxonomicStatus() { return taxonomicStatus; }
		/** @return true if the data source treats the matched name as a synonym. */
		public boolean isSynonym() { return synonym; }
		/** @return the edit distance between the canonical forms of the input and matched names. */
		public int getEditDistance() { return editDistance; }
		/** @return the classification of the taxon, names separated by |. */
		public String getClassificationPath() { return classificationPath; }
		/** @return the ranks of the names in the classification path, separated by |. */
		public String getClassificationRanks() { return classificationRanks; }

		/** @return the authorship of the matched name, the matched name less its canonical form. */
		public String getMatchedAuthorship() {
			return authorshipOf(matchedName, matchedCanonical);
		}

		/** @return the authorship of the current name. */
		public String getCurrentAuthorship() {
			return authorshipOf(currentName, currentCanonical);
		}

		/**
		 * @param rank name of a rank, e.g. kingdom, family
		 * @return the name at that rank in the classification path, or an empty string
		 */
		public String getClassificationAt(String rank) {
			if (classificationPath.length() == 0 || classificationRanks.length() == 0) {
				return "";
			}
			String[] names = classificationPath.split("\\|");
			String[] ranks = classificationRanks.split("\\|");
			for (int i = 0; i < ranks.length && i < names.length; i++) {
				if (ranks[i].equalsIgnoreCase(rank)) {
					return names[i];
				}
			}
			return "";
		}

		/** @return true if the canonical form of the input name was matched exactly. */
		public boolean isExact() {
			return MATCH_EXACT.equals(matchType);
		}

		/** @return true if the canonical form of the input name was matched fuzzily. */
		public boolean isFuzzy() {
			return MATCH_FUZZY.equals(matchType);
		}
	}

	/**
	 * Obtain the authorship part of a name string given its canonical form.
	 *
	 * @param name the name string with authorship
	 * @param canonical the canonical form of the name
	 * @return the remainder of the name after the canonical form, or an empty string
	 */
	static String authorshipOf(String name, String canonical) {
		if (name == null || canonical == null || canonical.length() == 0) {
			return "";
		}
		if (name.startsWith(canonical)) {
			return name.substring(canonical.length()).trim();
		}
		return "";
	}

	/**
	 * Verify a name string with GNverifier.
	 *
	 * @param nameString the name to verify
	 * @param dataSourceIds the data sources to limit the results to, none for any source
	 * @param allMatches if true, return every match in the listed sources, otherwise only the best one
	 * @return the matches found, an empty list if none
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static List<Verification> verify(String nameString, List<Integer> dataSourceIds, boolean allMatches) throws CurationException {
		List<Verification> result = new ArrayList<Verification>();
		if (nameString == null || nameString.trim().length() == 0) {
			return result;
		}
		StringBuilder url = new StringBuilder(GN_VERIFIER_URL).append("verifications/")
				.append(URLEncoder.encode(nameString.trim(), StandardCharsets.UTF_8).replace("+", "%20"));
		List<String> query = new ArrayList<String>();
		if (dataSourceIds != null && dataSourceIds.size() > 0) {
			StringBuilder ids = new StringBuilder();
			for (Integer id : dataSourceIds) {
				if (ids.length() > 0) { ids.append(","); }
				ids.append(id);
			}
			query.add("data_sources=" + ids);
		}
		if (allMatches) {
			query.add("all_matches=true");
		}
		if (query.size() > 0) {
			url.append("?").append(String.join("&", query));
		}
		JSONObject response = (JSONObject) getJson(url.toString());
		JSONArray names = (JSONArray) response.get("names");
		if (names == null || names.isEmpty()) {
			return result;
		}
		JSONObject name = (JSONObject) names.get(0);
		String matchType = value(name, "matchType");
		if (matchType.equals(MATCH_NONE)) {
			return result;
		}
		JSONArray results = (JSONArray) name.get("results");
		if (results != null) {
			Iterator<?> i = results.iterator();
			while (i.hasNext()) {
				result.add(new Verification(matchType, (JSONObject) i.next()));
			}
		} else if (name.get("bestResult") != null) {
			result.add(new Verification(matchType, (JSONObject) name.get("bestResult")));
		}
		return result;
	}

	/**
	 * Verify a name string with GNverifier, returning the best match only.
	 *
	 * @param nameString the name to verify
	 * @param dataSourceIds the data sources to limit the result to, none for any source
	 * @return the best match, or null if none was found
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static Verification verifyBest(String nameString, List<Integer> dataSourceIds) throws CurationException {
		List<Verification> matches = verify(nameString, dataSourceIds, false);
		if (matches.isEmpty()) {
			return null;
		}
		return matches.get(0);
	}

	/**
	 * Parse a scientific name into its canonical form and authorship with GNparser.
	 *
	 * @param name the name to parse
	 * @return a vector containing the canonical form of the name and its authorship, empty if
	 *   the name could not be parsed.
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static Vector<String> parseName(String name) throws CurationException {
		Vector<String> result = new Vector<String>();
		if (name == null || name.trim().length() == 0) {
			return result;
		}
		String url = GN_PARSER_URL + URLEncoder.encode(name.trim(), StandardCharsets.UTF_8).replace("+", "%20");
		JSONArray response = (JSONArray) getJson(url);
		if (response.isEmpty()) {
			return result;
		}
		JSONObject parsed = (JSONObject) response.get(0);
		if (!Boolean.parseBoolean(value(parsed, "parsed"))) {
			return result;
		}
		JSONObject canonical = (JSONObject) parsed.get("canonical");
		String canonicalName = canonical == null ? "" : value(canonical, "full");
		String authorship = "";
		JSONObject authorshipObject = (JSONObject) parsed.get("authorship");
		if (authorshipObject != null) {
			authorship = value(authorshipObject, "verbatim");
		}
		if (canonicalName.length() > 0) {
			result.add(canonicalName);
			result.add(authorship);
		}
		return result;
	}

	/**
	 * Find the name, with its authorship, that best matches a scientific name (exactly or fuzzily,
	 * on its canonical form) in a set of data sources.
	 *
	 * @param scientificName the name to search for
	 * @param sourceID one or more GNverifier data source ids, separated by | or commas
	 * @return the matched name with its authorship, or null if there is no match
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static String searchLexicalGroupInGNI(String scientificName, String sourceID) throws CurationException {
		List<Integer> ids = new ArrayList<Integer>();
		if (sourceID != null) {
			for (String id : sourceID.split("[|,]")) {
				if (id.trim().length() > 0) {
					try {
						ids.add(Integer.valueOf(id.trim()));
					} catch (NumberFormatException e) {
						throw new CurationException("Not a Global Names data source id: " + id);
					}
				}
			}
		}
		logger.debug("Searching GNverifier for " + scientificName + " in data sources " + ids);
		Verification match = verifyBest(scientificName, ids);
		if (match == null || match.getMatchedName().length() == 0) {
			return null;
		}
		logger.debug("GNverifier match: " + match.getMatchedName());
		return match.getMatchedName();
	}

	/**
	 * Find the name, with its authorship, that best matches a scientific name in any data source.
	 *
	 * @param scientificName the name to search for
	 * @return the matched name with its authorship, or null if there is no match
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static String searchAnyInGNI(String scientificName) throws CurationException {
		Verification match = verifyBest(scientificName, Collections.emptyList());
		if (match == null || match.getMatchedName().length() == 0) {
			return null;
		}
		return match.getMatchedName();
	}

	/**
	 * Find the name that best matches a scientific name in any data source, as a canonical
	 * name and authorship.
	 *
	 * @param scientificName the name to search for
	 * @return a vector containing the matched name and its authorship, or null if there is no match
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static Vector<String> resolveDataSourcesNameInLexicalGroupFromGNIAny(String scientificName) throws CurationException {
		Verification match = verifyBest(scientificName, Collections.emptyList());
		return asNameAndAuthorship(match);
	}

	/**
	 * Find the name that best matches a scientific name in the nomenclators and taxonomic
	 * databases preferred for validating names (IPNI, Index Fungorum, WoRMS, the Catalogue of Life),
	 * as a canonical name and authorship.
	 *
	 * @param scientificName the name to search for
	 * @return a vector containing the matched name and its authorship, or null if there is no match
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static Vector<String> resolveDataSourcesNameInLexicalGroupFromGNI(String scientificName) throws CurationException {
		List<Integer> sources = new ArrayList<Integer>();
		sources.add(DATA_SOURCE_IPNI);
		sources.add(DATA_SOURCE_INDEX_FUNGORUM);
		sources.add(DATA_SOURCE_WORMS);
		sources.add(DATA_SOURCE_COL);
		Verification match = verifyBest(scientificName, sources);
		return asNameAndAuthorship(match);
	}

	/**
	 * Find the kingdoms in which a canonical name is found, as an exact match, in the
	 * Catalogue of Life, the GBIF Backbone Taxonomy and WoRMS, with the authorships found
	 * in each.  A name found in more than one kingdom is a hemihomonym, and needs its
	 * authorship (or other context) to tell which name is meant.  Authorships that differ
	 * only in case, spacing or punctuation (e.g. "de Laub." and "DeLaub.") are listed once.
	 *
	 * @param canonicalName a canonical name, without authorship
	 * Kingdoms where no authorship was found are left out; Metazoa is counted as Animalia
	 * and Viridiplantae as Plantae.
	 *
	 * @return the authorships found, by kingdom, empty if the name was not found
	 *   with a classification and authorship.
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static Map<String, List<String>> authorshipsByKingdom(String canonicalName) throws CurationException {
		List<Integer> sources = new ArrayList<Integer>();
		sources.add(DATA_SOURCE_COL);
		sources.add(DATA_SOURCE_GBIF_BACKBONE);
		sources.add(DATA_SOURCE_WORMS);
		Map<String, List<String>> result = new LinkedHashMap<String, List<String>>();
		Map<String, List<String>> seen = new HashMap<String, List<String>>();
		for (Verification match : verify(canonicalName, sources, true)) {
			String kingdom = match.getClassificationAt("kingdom");
			if (kingdom.equals("Metazoa")) {
				kingdom = "Animalia";
			} else if (kingdom.equals("Viridiplantae")) {
				kingdom = "Plantae";
			}
			String authorship = match.getMatchedAuthorship();
			String key = authorship.toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
			if (key.length() > 0 && match.isExact() && kingdom.length() > 0 && match.getMatchedCanonicalSimple().equals(canonicalName.trim())) {
				if (!result.containsKey(kingdom)) {
					result.put(kingdom, new ArrayList<String>());
					seen.put(kingdom, new ArrayList<String>());
				}
				if (!seen.get(kingdom).contains(key)) {
					seen.get(kingdom).add(key);
					result.get(kingdom).add(authorship);
				}
			}
		}
		return result;
	}

	private static Vector<String> asNameAndAuthorship(Verification match) {
		if (match == null || match.getMatchedCanonical().length() == 0) {
			return null;
		}
		Vector<String> result = new Vector<String>();
		result.add(match.getMatchedCanonical());
		result.add(match.getMatchedAuthorship());
		return result;
	}

	/**
	 * Look up the GNverifier id of a data source from its title or short title.
	 *
	 * @param title the title or short title of the data source, e.g. IPNI, WoRMS, Index Fungorum
	 * @return the id of the data source as a string, or null if no data source has that title
	 * @throws CurationException if the service can not be reached or its response not read
	 */
	public static String getGNIDataSourceID(String title) throws CurationException {
		if (title == null) {
			return null;
		}
		synchronized (GNISupportingService.class) {
			if (dataSourceIds == null) {
				Map<String,String> ids = new HashMap<String,String>();
				JSONArray sources = (JSONArray) getJson(GN_VERIFIER_URL + "data_sources");
				Iterator<?> i = sources.iterator();
				while (i.hasNext()) {
					JSONObject source = (JSONObject) i.next();
					String id = value(source, "id");
					String shortTitle = value(source, "titleShort").toLowerCase();
					String longTitle = value(source, "title").toLowerCase();
					if (shortTitle.length() > 0) { ids.putIfAbsent(shortTitle, id); }
					if (longTitle.length() > 0) { ids.putIfAbsent(longTitle, id); }
				}
				dataSourceIds = ids;
			}
			return dataSourceIds.get(title.trim().toLowerCase());
		}
	}

	/**
	 * @return the GNverifier id of IPNI
	 */
	public static String getIPNISourceId() {
		return Integer.toString(DATA_SOURCE_IPNI);
	}

	private static Object getJson(String url) throws CurationException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(TIMEOUT)
				.header("Accept", "application/json")
				.header("User-Agent", USER_AGENT)
				.GET().build();
		try {
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				throw new CurationException("Global Names service returned HTTP status " + response.statusCode() + " for " + url);
			}
			return new JSONParser().parse(response.body());
		} catch (IOException e) {
			throw new CurationException("Unable to reach the Global Names service at " + url + ": " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CurationException("Interrupted while waiting for the Global Names service: " + e.getMessage());
		} catch (ParseException | ClassCastException e) {
			throw new CurationException("Unable to read the response of the Global Names service at " + url + ": " + e.getMessage());
		}
	}

	private static String value(JSONObject json, String key) {
		Object value = json.get(key);
		return value == null ? "" : value.toString();
	}

	private static int intValue(JSONObject json, String key) {
		Object value = json.get(key);
		if (value instanceof Number) {
			return ((Number) value).intValue();
		}
		return -1;
	}
}
