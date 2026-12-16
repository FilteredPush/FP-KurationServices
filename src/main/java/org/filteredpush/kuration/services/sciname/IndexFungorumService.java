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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.kuration.util.CurationException;

import edu.harvard.mcz.nametools.AuthorNameComparator;
import edu.harvard.mcz.nametools.ICNafpAuthorNameComparator;
import edu.harvard.mcz.nametools.NameComparison;
import edu.harvard.mcz.nametools.NameUsage;

/**
 * Provides support for scientific name validation against Index Fungorum, through the Global Names
 * verifier, which holds the Index Fungorum names (as its data source
 * {@link GNISupportingService#DATA_SOURCE_INDEX_FUNGORUM}).
 *
 * @author mole
 *
 */
public class IndexFungorumService extends SciNameServiceParent  {

	private static final Log logger = LogFactory.getLog(IndexFungorumService.class);

	private static final String LSID_PREFIX = "urn:lsid:indexfungorum.org:names:";

	protected AuthorNameComparator authorNameComparator;

	/**
	 * @throws IOException if the Global Names verifier can not be reached.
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
	 * Check that the Global Names verifier can be reached.
	 *
	 * @throws IOException if it can not.
	 */
	protected void test() throws IOException {
		try {
			GNISupportingService.getGNIDataSourceID("Index Fungorum");
		} catch (CurationException e) {
			throw new IOException(e.getMessage());
		}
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
			List<Integer> sources = new ArrayList<Integer>();
			sources.add(GNISupportingService.DATA_SOURCE_INDEX_FUNGORUM);
			List<GNISupportingService.Verification> matches = GNISupportingService.verify(taxonName, sources, true);
			Iterator<GNISupportingService.Verification> i = matches.iterator();
			while (i.hasNext() && !result) {
				GNISupportingService.Verification match = i.next();
				String name = match.getMatchedCanonical();
				if (match.isExact() && name.equals(taxonName)) {
					String authorship = withoutTrailingYear(match.getMatchedAuthorship());
					String recnum = match.getRecordId();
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
						validatedNameUsage.setTaxonomicStatus(match.getTaxonomicStatus());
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
			addToComment("Unable to search IndexFungorum through the Global Names verifier: " + e.getMessage());
		}
		if (!result) {
			addToComment("No match found in IndexFungorum.");
		}
		return result;
	}

}
