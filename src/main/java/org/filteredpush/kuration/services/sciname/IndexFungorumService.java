/**
 * IndexFungorumService.java
 *
 * Copyright 2015-2026 President and Fellows of Harvard College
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
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.kuration.util.CurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import edu.harvard.mcz.nametools.AuthorNameComparator;
import edu.harvard.mcz.nametools.ICNafpAuthorNameComparator;
import edu.harvard.mcz.nametools.NameComparison;
import edu.harvard.mcz.nametools.NameUsage;

/**
 * Provides support for scientific name validation against Index Fungorum, through the Index Fungorum
 * web service ({@value #INDEX_FUNGORUM_URL}, queried with HTTP GET), with a failover to the
 * Index Fungorum names held by the Global Names verifier (its data source
 * {@link GNISupportingService#DATA_SOURCE_INDEX_FUNGORUM}).
 *
 * @author mole
 *
 */
public class IndexFungorumService extends SciNameServiceParent  {

	private static final Log logger = LogFactory.getLog(IndexFungorumService.class);

	private static final String LSID_PREFIX = "urn:lsid:indexfungorum.org:names:";

	/** The Index Fungorum web service. */
	public static final String INDEX_FUNGORUM_URL = "https://www.indexfungorum.org/ixfwebservice/fungus.asmx/";

	private static final String USER_AGENT = "FP-KurationServices/2.0 (+https://github.com/FilteredPush/FP-KurationServices)";

	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(20))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	/** The most records to request from a name search, which matches names starting with the search text. */
	private static final int MAX_RECORDS = 200;

	protected AuthorNameComparator authorNameComparator;

	/**
	 * @throws IOException if neither Index Fungorum nor the Global Names verifier can be reached.
	 */
	public IndexFungorumService() throws IOException {
		super();
		initSciName();
		test();
	}

	protected void initSciName(){
		authorNameComparator = new ICNafpAuthorNameComparator(.70d,.5d);
		validatedNameUsage = new NameUsage("IndexFungorum",authorNameComparator);
	}

	/**
	 * Check that Index Fungorum, or failing that the Global Names verifier, can be reached.
	 *
	 * @throws IOException if neither can.
	 */
	protected void test() throws IOException {
		try {
			Document response = getXML(INDEX_FUNGORUM_URL + "IsAlive");
			if (!"true".equalsIgnoreCase(response.getDocumentElement().getTextContent().trim())) {
				throw new CurationException("Index Fungorum reports that it is not alive.");
			}
		} catch (CurationException e) {
			logger.warn(e.getMessage());
			try {
				GNISupportingService.getGNIDataSourceID("Index Fungorum");
			} catch (CurationException e1) {
				throw new IOException(e.getMessage() + " " + e1.getMessage());
			}
		}
	}

	/**
	 * Search the Index Fungorum web service for the names that are exactly a scientific name.
	 *
	 * @param taxonName the scientific name, without authorship
	 * @return a list of {record number, name, authorship, current name} for each name found, in the
	 *   order Index Fungorum returned them; the current name is empty if Index Fungorum gives none.
	 * @throws CurationException if Index Fungorum can not be reached or its response not read.
	 */
	public static List<String[]> searchIndexFungorum(String taxonName) throws CurationException {
		String name = taxonName.trim().replaceAll("\\s+", " ");
		String url = INDEX_FUNGORUM_URL + "NameSearch?SearchText=" + URLEncoder.encode(name, StandardCharsets.UTF_8)
				+ "&AnywhereInText=false&MaxNumber=" + MAX_RECORDS;
		Document response = getXML(url);
		List<String[]> result = new ArrayList<String[]>();
		NodeList records = response.getElementsByTagName("IndexFungorum");
		for (int i = 0; i < records.getLength(); i++) {
			Element record = (Element) records.item(i);
			String foundName = textOf(record, "NAME_x0020_OF_x0020_FUNGUS");
			String recordNumber = textOf(record, "RECORD_x0020_NUMBER");
			if (foundName.equals(name) && recordNumber.length() > 0) {
				result.add(new String[] { recordNumber, foundName, textOf(record, "AUTHORS"), textOf(record, "CURRENT_x0020_NAME") });
			}
		}
		return result;
	}

	private static String textOf(Element element, String childName) {
		NodeList children = element.getElementsByTagName(childName);
		if (children.getLength() == 0) {
			return "";
		}
		Node child = children.item(0);
		return child.getTextContent() == null ? "" : child.getTextContent().trim();
	}

	private static Document getXML(String url) throws CurationException {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.header("Accept", "text/xml")
				.header("User-Agent", USER_AGENT)
				.timeout(Duration.ofSeconds(30))
				.GET().build();
		try {
			HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				throw new CurationException("Index Fungorum returned HTTP status " + response.statusCode() + " for " + url);
			}
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setExpandEntityReferences(false);
			DocumentBuilder builder = factory.newDocumentBuilder();
			return builder.parse(new InputSource(new StringReader(response.body())));
		} catch (IOException | SAXException | ParserConfigurationException e) {
			throw new CurationException("Unable to query Index Fungorum: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CurationException("Interrupted while querying Index Fungorum");
		}
	}

	/**
	 * Failover: the Index Fungorum names held by the Global Names verifier that are exactly a scientific name,
	 * in the form returned by {@link #searchIndexFungorum(String)}.
	 */
	private static List<String[]> searchIndexFungorumThroughGlobalNames(String taxonName) throws CurationException {
		List<String[]> result = new ArrayList<String[]>();
		List<Integer> sources = new ArrayList<Integer>();
		sources.add(GNISupportingService.DATA_SOURCE_INDEX_FUNGORUM);
		Iterator<GNISupportingService.Verification> i = GNISupportingService.verify(taxonName, sources, true).iterator();
		while (i.hasNext()) {
			GNISupportingService.Verification match = i.next();
			if (match.isExact() && match.getMatchedCanonical().equals(taxonName)) {
				String current = match.isSynonym() ? match.getCurrentCanonical() : match.getMatchedCanonical();
				result.add(new String[] { match.getRecordId(), match.getMatchedCanonical(), withoutTrailingYear(match.getMatchedAuthorship()), current });
			}
		}
		return result;
	}

	@Override
	protected String getServiceImplementationName() {
		return "IndexFungorum";
	}

	/**
	 * Remove a trailing year of publication, which Index Fungorum appends to authorships
	 * (e.g. Pers. 1794), and which botanical authorships do not include.
	 *
	 * @param authorship an authorship string
	 * @return the authorship without a trailing year
	 */
	public static String withoutTrailingYear(String authorship) {
		if (authorship==null) {
			return null;
		}
		return authorship.replaceFirst(",?\\s*\\[?\\d{4}\\]?$", "").trim();
	}

	@Override
	protected boolean nameSearchAgainstServices(NameUsage toCheck) {
		boolean result = false;
		addToServiceName("IndexFungorum");
		String taxonName = toCheck.getOriginalScientificName();
		try {
			List<String[]> matches;
			try {
				matches = searchIndexFungorum(taxonName);
			} catch (CurationException e) {
				logger.warn("Index Fungorum unavailable, failing over to the Global Names verifier: " + e.getMessage());
				addToComment("Index Fungorum could not be reached (" + e.getMessage() + "), checked the Index Fungorum names held by the Global Names verifier.");
				matches = searchIndexFungorumThroughGlobalNames(taxonName);
			}
			Iterator<String[]> i = matches.iterator();
			while (i.hasNext() && !result) {
				String[] match = i.next();
				if (match[1].equals(taxonName)) {
					String authorship = match[2];
					String recnum = match[0];
					String currentName = match[3];
					String lsid = LSID_PREFIX + recnum;
					logger.debug("\"" + taxonName + "\", \"" + lsid +  "\"");
					double similarity = 0d;
					String matchDescription = null;
					if (authorship.equals(toCheck.getOriginalAuthorship())) {
						similarity = 1d;
						matchDescription = NameComparison.MATCH_EXACT;
					} else {
						similarity = AuthorNameComparator.calulateSimilarityOfAuthor(toCheck.getOriginalAuthorship(), authorship);
						logger.debug(similarity);
						if (similarity>.75d) {
							matchDescription = NameComparison.MATCH_AUTHSIMILAR;
						}
					}
					if (matchDescription!=null) {
						validatedNameUsage = new NameUsage("IndexFungorum",authorNameComparator, toCheck.getOriginalScientificName(), toCheck.getOriginalAuthorship());
						validatedNameUsage.setScientificName(taxonName);
						try {
							validatedNameUsage.setKey(Integer.parseInt(recnum));
						} catch (NumberFormatException e) {
							logger.debug(e.getMessage());
						}
						validatedNameUsage.setGuid(lsid);
						validatedNameUsage.setAuthorship(authorship);
						if (currentName.length() > 0) {
							validatedNameUsage.setTaxonomicStatus(currentName.equals(taxonName) ? "accepted" : "synonym");
							validatedNameUsage.setAcceptedName(currentName);
						}
						validatedNameUsage.setMatchDescription(matchDescription);
						validatedNameUsage.setAuthorshipStringEditDistance(similarity);
						validatedNameUsage.setInputDbPK(toCheck.getInputDbPK());
						validatedNameUsage.setOriginalScientificName(toCheck.getOriginalScientificName());
						validatedNameUsage.setOriginalAuthorship(toCheck.getOriginalAuthorship());
						result = true;
						if (similarity==1d) {
							addToComment("Found exact match in IndexFungorum.");
							setCurationStatus(CurationComment.CORRECT);
						} else {
							addToComment("Found plausible match in IndexFungorum. " + validatedNameUsage.getMatchDescription());
						}
					}
				}
			}
		} catch (CurationException e) {
			logger.error(e.getMessage(),e);
			addToComment("Unable to search IndexFungorum: " + e.getMessage());
		}
		if (!result) {
			addToComment("No match found in IndexFungorum.");
		}
		return result;
	}

}
