/**
 * COLService.java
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

import edu.harvard.mcz.nametools.AuthorNameComparator;
import edu.harvard.mcz.nametools.ICZNAuthorNameComparator;
import edu.harvard.mcz.nametools.NameComparison;
import edu.harvard.mcz.nametools.NameUsage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.util.SciNameCacheValue;

/**
 * Validate scientific names against the Catalogue of Life, through the ChecklistBank API
 * (https://api.checklistbank.org/), using the Catalogue of Life client of sci_name_qc.
 *
 * @author Tianhong Song
 * @author Paul J. Morris
 *
 */
public class COLService extends SciNameServiceParent {

	private static final Log logger = LogFactory.getLog(COLService.class);

	/** Ranks (as ChecklistBank names them) of the names this service validates. */
	private static final List<String> SPECIES_AND_BELOW = Arrays.asList(
			"species", "subspecies", "infraspecific name", "variety", "subvariety", "form", "subform");

	private org.filteredpush.qc.sciname.services.COLService colService;

	/**
	 * Validate names against the latest release of the Catalogue of Life.
	 */
	public COLService() {
		this(null);
	}

	/**
	 * Validate names against a release of the Catalogue of Life.
	 *
	 * @param datasetKey the ChecklistBank dataset key or alias of the release, or null for the latest release.
	 */
	public COLService(String datasetKey) {
		super();
		colService = new org.filteredpush.qc.sciname.services.COLService(datasetKey);
		initSciName();
	}

	protected void initSciName() {
		validatedNameUsage = new NameUsage("Catalog Of Life",new ICZNAuthorNameComparator(.75d, .5d));
	}

	@Override
	protected String getServiceImplementationName() {
		return "Catalog Of Life";
	}

    @Override
    public boolean nameSearchAgainstServices(NameUsage toCheck)  {
    	boolean result = false;
    	String name = toCheck.getOriginalScientificName();
    	String author = toCheck.getOriginalAuthorship();
    	if (author==null) {
    		author = "";
    	}

        String key = getKey(name, author);
        if(useCache && sciNameCache.containsKey(key)){
            SciNameCacheValue hitValue = (SciNameCacheValue) sciNameCache.get(key);
            addToComment(hitValue.getComment());
            setCurationStatus(hitValue.getStatus());
            addToServiceName(hitValue.getSource());
            validatedNameUsage.setAuthorship(hitValue.getAuthor());
            validatedNameUsage.setScientificName(hitValue.getTaxon());
            return hitValue.getHasResult();
        }
        addToServiceName(getServiceImplementationName());

        List<NameUsage> matches = null;
        try {
        	matches = colService.lookupName(name);
        } catch (IOException e) {
        	addToComment("Error requesting information from the Catalog of Life service: " + e.getMessage());
        	logger.error(e.getMessage());
        }
        if (matches!=null) {
        	List<NameUsage> filteredResults = new ArrayList<NameUsage>();
        	Iterator<NameUsage> i = matches.iterator();
        	while (i.hasNext()) {
        		NameUsage aResult = i.next();
        		if (aResult.getRank()!=null && SPECIES_AND_BELOW.contains(aResult.getRank().toLowerCase())) {
        			filteredResults.add(aResult);
        		} else {
        			logger.debug("Excluding: " + aResult.getScientificName() + " at rank " + aResult.getRank());
        		}
        	}
        	if (matches.size()==0) {
        		addToComment("Cannot find matches in Catalog of Life service");
        	} else if (filteredResults.size()==0) {
        		addToComment("The original scientificName is a " + matches.get(0).getRank() + ", not at species level");
        	} else if (filteredResults.size()>1) {
        		addToComment("More than one (" + filteredResults.size() +") match in Catalog of Life service, may be homonym or hemihomonym.");
        	}

        	i = filteredResults.iterator();
        	while (i.hasNext() && !result) {
        		NameUsage aResult = i.next();
        		String status = aResult.getTaxonomicStatus()==null ? "" : aResult.getTaxonomicStatus();
        		String authorship = aResult.getAuthorship()==null ? "" : aResult.getAuthorship();
        		if (status.equals("ACCEPTED") || status.equals("PROVISIONALLY_ACCEPTED")) {
        			AuthorNameComparator comparator = this.getAuthorNameComparator(authorship, "");
        			NameComparison comparison = comparator.compare(author, authorship);
        			logger.debug(comparison.getMatchType());
        			if (comparison.getMatchType().equals(NameComparison.MATCH_EXACT) || filteredResults.size()==1) {
        				// As with the retired COL webservice: a single accepted match is taken, its authorship is compared by the caller.
        				setFromMatch(toCheck, aResult);
        				validatedNameUsage.setAcceptedName(aResult.getScientificName());
        				validatedNameUsage.setAcceptedAuthorship(authorship);
        				addToComment("Found accepted name " + validatedNameUsage.getScientificName() + " " + validatedNameUsage.getAuthorship() +" in Catalog of Life service.");
        				result = true;
        			} else if (author.trim().length()==0) {
        				addToComment("Could be: " + aResult.getScientificName() + " " + authorship );
        			} else if (comparison.getMatchType().equals(NameComparison.MATCH_PARENTHESIESDIFFER)) {
        				setFromMatch(toCheck, aResult);
        				validatedNameUsage.setAcceptedName(aResult.getScientificName());
        				validatedNameUsage.setAcceptedAuthorship(authorship);
        				addToComment("Found accepted name differing only in parenthesies " + validatedNameUsage.getScientificName() + " " + validatedNameUsage.getAuthorship() +" in Catalog of Life service.");
        				result = true;
        			}
        		} else if (status.equals("SYNONYM") && filteredResults.size()==1) {
        			setFromMatch(toCheck, aResult);
        			validatedNameUsage.setAcceptedName(aResult.getAcceptedName());
        			validatedNameUsage.setAcceptedAuthorship(aResult.getAcceptedAuthorship());
        			addToComment("Found and resolved synonym " + validatedNameUsage.getScientificName() + " " + validatedNameUsage.getAuthorship() +" in Catalog of Life service.");
        			result = true;
        		} else if (status.equals("AMBIGUOUS_SYNONYM") || status.equals("SYNONYM")) {
        			addToComment("Found but could not resolve synonym " + aResult.getScientificName() + " " + authorship);
        		}
        	}
        }
        addToCache(result);
		if (!result) {
			addToComment("No match found in Catalog of Life.");
		}
        return result;
	}

    private void setFromMatch(NameUsage toCheck, NameUsage match) {
    	validatedNameUsage.setScientificName(match.getScientificName());
    	validatedNameUsage.setAuthorship(match.getAuthorship());
    	validatedNameUsage.setGuid(match.getGuid());
    	validatedNameUsage.setTaxonomicStatus(match.getTaxonomicStatus());
    	validatedNameUsage.setRank(match.getRank());
    	validatedNameUsage.setKingdom(match.getKingdom());
    	validatedNameUsage.setPhylum(match.getPhylum());
    	validatedNameUsage.setClazz(match.getClazz());
    	validatedNameUsage.setOrder(match.getOrder());
    	validatedNameUsage.setFamily(match.getFamily());
    	validatedNameUsage.setOriginalAuthorship(toCheck.getOriginalAuthorship());
    	validatedNameUsage.setOriginalScientificName(toCheck.getOriginalScientificName());
    }

}
