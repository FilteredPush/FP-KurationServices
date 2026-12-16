/** 
 * IPNIService.java 
 * 
 * Copyright 2012 President and Fellows of Harvard College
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
import edu.harvard.mcz.nametools.ICNafpAuthorNameComparator;
import edu.harvard.mcz.nametools.NameComparison;
import edu.harvard.mcz.nametools.NameUsage;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.kuration.util.CurationException;
import org.filteredpush.kuration.util.SciNameCacheValue;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Vector;


/**
 * Provides support for scientific name validation against IPNI, the International Plant Names Index,
 * through the Global Names verifier, which holds the IPNI names (as its data source 
 * {@link GNISupportingService#DATA_SOURCE_IPNI}).
 * 
 * @author Lei Dou
 * @author mole
 *
 */
public class IPNIService extends SciNameServiceParent {
	
	private static final Log logger = LogFactory.getLog(IPNIService.class);
	
	private final static String ipniLSIDPrefix = "urn:lsid:ipni.org:names:";
	
	private String IPNIlsid = null;	
	private boolean homonymFlag = false;
	
    
    public IPNIService(){
    	super();
    	initSciName();
	}
			
    protected void initSciName() { 
		validatedNameUsage = new NameUsage("IPNI",new ICNafpAuthorNameComparator(.70d, .5d));
		homonymFlag = false;
    }
    

	public String getLSID(){
		return IPNIlsid;
	}
		

	private String constructIPNILSID(String id){
		return ipniLSIDPrefix+id;
	}
	
	/**
	 * Search IPNI (through the Global Names verifier) for a scientificName, obtain a list of zero to 
	 * many matches where the authorship is an exact match (ignoring spaces), or is a matching
	 * abbreviation of the provided authorship.
	 * 
	 * @param taxon the scientific name to check
	 * @param author the author to find amongst the results
	 * @return a list of NameUsage instances on for each case of a matching name and authorship
	 * @throws CurationException if unable to connect with the Global Names verifier.
	 */
	public List<NameUsage> plantNameSearch(String taxon, String author) throws CurationException { 
		List<NameUsage> result = new ArrayList<NameUsage>();
		if (taxon==null || taxon.trim().length()==0) { 
			return result;
		}
		List<Integer> sources = new ArrayList<Integer>();
		sources.add(GNISupportingService.DATA_SOURCE_IPNI);
		List<GNISupportingService.Verification> matches = GNISupportingService.verify(taxon, sources, true);
		Iterator<GNISupportingService.Verification> i = matches.iterator();
		while (i.hasNext()) { 
			GNISupportingService.Verification match = i.next();
			if (!match.isExact()) { 
				continue;
			}
			String foundId = ipniIdOf(match);
			String foundTaxon = match.getMatchedCanonical();
			String foundAuthor = match.getMatchedAuthorship();
			logger.debug(foundTaxon);
			logger.debug(foundAuthor);
			NameUsage usage = new NameUsage();
			usage.setKey(keyOf(foundId));
			usage.setScientificName(foundTaxon);
			usage.setAuthorship(foundAuthor);
			usage.setGuid(constructIPNILSID(foundId));
			usage.setAuthorComparator(new ICNafpAuthorNameComparator(.70d,.5d));
			usage.setOriginalAuthorship(author);
			usage.setOriginalScientificName(taxon);
			NameComparison comparison = usage.getAuthorComparator().compare(author, foundAuthor);
			logger.debug(comparison.getSimilarity());
			usage.setAuthorshipStringEditDistance(comparison.getSimilarity());
			usage.setMatchDescription(comparison.getMatchType());
			if(     foundTaxon.toLowerCase().equals(taxon.toLowerCase().trim()) 
					&&
					(
					  comparison.getMatchType().equals(NameComparison.MATCH_EXACT)
					  ||
					  comparison.getSimilarity()==1d
					  ||
					  comparison.getMatchType().equals(NameComparison.MATCH_SAMEBUTABBREVIATED)
					  ||
					  comparison.getMatchType().equals(NameComparison.MATCH_AUTHSIMILAR)
					  ||
					  comparison.getMatchType().equals(NameComparison.MATCH_ADDSAUTHOR)
		            )
				)
			{
				logger.debug("Matched");
				result.add(usage);
			}
		}
		return result;
	}

	/**
	 * Obtain the IPNI identifier (e.g. 295763-1) of a match from the Global Names verifier, from its
	 * link to IPNI (https://www.ipni.org/n/{id}), or failing that from its record id.
	 */
	private static String ipniIdOf(GNISupportingService.Verification match) { 
		String outlink = match.getOutlink();
		int at = outlink.lastIndexOf("/n/");
		if (at > -1) { 
			return outlink.substring(at + 3);
		}
		return match.getRecordId().replaceFirst("^bare-name-", "");
	}

	/**
	 * An integer key for an IPNI identifier, its digits, as the retired IPNI client used.
	 */
	private static int keyOf(String ipniId) { 
		try { 
			return Integer.parseInt(ipniId.replaceAll("[^0-9]", ""));
		} catch (NumberFormatException e) { 
			return ipniId.hashCode();
		}
	}
	
    protected String handleSearchResults(List<NameUsage> searchResults) { 
		String id = null;
		if (searchResults.size()==1) { 
			NameUsage match = searchResults.get(0);
			int iid = match.getKey();
			id = Integer.toString(iid);
			//got one  match by searching in IPNI
			IPNIlsid = match.getGuid(); 
			String correctedScientificName = match.getScientificName();
			String correctedAuthor = match.getAuthorship();
			validatedNameUsage.setScientificName(correctedScientificName);
			validatedNameUsage.setAuthorship(correctedAuthor);
			validatedNameUsage.setGuid(IPNIlsid);
			logger.debug(match.getGuid());
			logger.debug(match.getMatchDescription());
			if ( match.getMatchDescription().equals(NameComparison.MATCH_EXACT)
					|| match.getAuthorshipStringEditDistance()==1d) { 
				addToComment("The scientific name and authorship are correct.  " + match.getMatchDescription());
			   setCurationStatus(CurationComment.CORRECT);
			} else if (match.getMatchDescription().equals(NameComparison.MATCH_SAMEBUTABBREVIATED)) { 
				addToComment("The scientific name and authorship are probably correct, but with a different abbreviation for the author (" + match.getOriginalAuthorship() + " vs. " + correctedAuthor + ").  " + match.getMatchDescription());
			   setCurationStatus(CurationComment.CORRECT);
			} else if (match.getMatchDescription().equals(NameComparison.MATCH_ADDSAUTHOR)) { 
				addToComment("An authorship (" + correctedAuthor + ") is suggested where none was provided.  " + match.getMatchDescription());
			   setCurationStatus(CurationComment.CURATED);
			} else if (match.getMatchDescription().equals(NameComparison.MATCH_ERROR) 
					|| match.getMatchDescription().equals(NameComparison.MATCH_DISSIMILAR)) {
				// no match to report
				addToComment("No match was found in IPNI.  " + match.getMatchDescription());
				id = null;
			} else { 
		        if (match.getAuthorshipStringEditDistance()>= match.getAuthorComparator().getSimilarityThreshold()) {
		        	addToComment("Scientific name authorship corrected.  " + match.getMatchDescription() + "  Similarity=" + match.getAuthorshipStringEditDistance());
				   setCurationStatus(CurationComment.CURATED);
		        } else { 
				   // too weak a match to report
				   id = null;
		        }
			}
		} else if (searchResults.size()>1) {  
		    addToComment("More than one (" + searchResults.size() + ") match in IPNI on scientific name, potential homonym.");
		    homonymFlag = true;
		    Iterator<NameUsage> i = searchResults.iterator();
		    boolean done = false;
		    double bestMatch = -1d;
		    while (i.hasNext() && !done) { 
		    	NameUsage match = i.next();
		    	addToComment("Possible match: " + match.getScientificName() + " " + match.getAuthorship() + " " + match.getTaxonomicStatus() );
		    	// pick the best match out of the search results.
		    	if (match.getAuthorshipStringEditDistance()>bestMatch) { 
		    		bestMatch = match.getAuthorshipStringEditDistance();
		    		if (match.getAuthorshipStringEditDistance()>= match.getAuthorComparator().getSimilarityThreshold()) {
		    			int iid = match.getKey();
		    			id = Integer.toString(iid);
		    			IPNIlsid = match.getGuid(); 
		    			validatedNameUsage.setScientificName(match.getScientificName());
		    			validatedNameUsage.setAuthorship(match.getAuthorship());
		    			validatedNameUsage.setGuid(IPNIlsid);
		    			addToComment("The scientific name and authorship are correct.");
		    			if (match.getMatchDescription().equals(NameComparison.MATCH_EXACT) || match.getAuthorshipStringEditDistance()==1d) { 
		    				addToComment("The scientific name and authorship are correct.  " + match.getMatchDescription());
		    				setCurationStatus(CurationComment.CORRECT);
		    			} else { 
		    				addToComment("Scientific name authorship corrected.  " + match.getMatchDescription() + "  Similarity=" + match.getAuthorshipStringEditDistance());
		    				setCurationStatus(CurationComment.CURATED);
		    			}
		    			if (match.getMatchDescription().equals(NameComparison.MATCH_EXACT)) {
		    				done = true;
		    			}
		    		}
		    	}
		    }
		}
		return id;
    }
  	
	
	/**
	 * Find the IPNI identifier of a name with exactly the given scientific name and authorship.
	 * 
	 * @param taxon the scientific name
	 * @param author the authorship
	 * @return the IPNI identifier of the name, or null if none matches exactly
	 * @throws CurationException if unable to connect with the Global Names verifier.
	 */
	public String simplePlantNameSearch(String taxon, String author) throws CurationException {
		Iterator<NameUsage> i = plantNameSearch(taxon, author).iterator();
		while (i.hasNext()) { 
			NameUsage usage = i.next();
			if (author!=null && usage.getAuthorship().toLowerCase().equals(author.toLowerCase().trim())) { 
				return usage.getGuid().substring(ipniLSIDPrefix.length());
			}
		}
		return null;
	}
	
	/**
	 * Special case of finding a name in IPNI that matches the canonical form of the supplied
	 * name, exactly or fuzzily, with the Global Names verifier. 
	 * 
	 * @param scientificName
	 * @return
	 * @throws CurationException
	 */
	private Vector<String> resolveIPNINameInLexicalGroupFromGNI(String scientificName) throws CurationException {
		//search for the name in IPNI with the Global Names verifier, matching its canonical form exactly or fuzzily
		String nameFromIPNIInLexicalGroup = GNISupportingService.searchLexicalGroupInGNI(scientificName,GNISupportingService.getIPNISourceId());
		if(nameFromIPNIInLexicalGroup == null){
			return null;
		}
		
		//parse name into scientific name and author by using the Global Names parser
		return GNISupportingService.parseName(nameFromIPNIInLexicalGroup);
	}
	

	
	public String getFoundKingdom() {
		String result = "";
		if (this.IPNIlsid!=null) {
			return "Plantae";
		}
		return result;
	}

	public String getFoundPhylum() {
		return "";
	}

	public String getFoundOrder() {
		return "";
	}

	public String getFoundClass() {
		return "";
	}

	public String getFoundFamily() {
		return "";
	}	
	

	@Override
	public AuthorNameComparator getAuthorNameComparator(String authorship,
			String kingdom) {
		return new ICNafpAuthorNameComparator(.75d, .5d);
	}

	@Override
	protected boolean nameSearchAgainstServices(NameUsage toCheck) {
		boolean result = false;
		homonymFlag = false;
		validatedNameUsage.setOriginalAuthorship(toCheck.getOriginalAuthorship());
		validatedNameUsage.setOriginalScientificName(toCheck.getOriginalScientificName());
		setCurationStatus(CurationComment.UNABLE_CURATED);
        
		String scientificName = toCheck.getOriginalScientificName();
		String author = toCheck.getOriginalAuthorship();
		
        String key = getKey(scientificName, author);
        if(useCache && sciNameCache.containsKey(key)){
            SciNameCacheValue hitValue = (SciNameCacheValue) sciNameCache.get(key);
            addToComment(hitValue.getComment());
            setCurationStatus(hitValue.getStatus());
            addToServiceName(hitValue.getSource());
            this.validatedNameUsage.setAuthorship(hitValue.getAuthor());
            this.validatedNameUsage.setScientificName(hitValue.getTaxon());
            //System.out.println("count  = " + count++);
            //System.out.println(key);
            return hitValue.getHasResult();
        }		

		//Try to find name in access IPNI failing over to GNI service
        
			//try to find it in IPNI service			
			try{
				String source = "";
				List<NameUsage> searchResults = plantNameSearch(scientificName, author);
				String id = handleSearchResults(searchResults);
				if(id != null){
				    source = "IPNI";
				    result = true;
				    logger.debug(id);
				    logger.debug(getCurationStatus().toString());
					addToComment("Found name in IPNI.");
				} else if (homonymFlag==true && toCheck.getAuthorship().trim().length()==0) { 
					addToComment("Found Homonyms in IPNI, but no authorship was provided, unable to disambiguate.");
					setCurationStatus(CurationComment.UNABLE_CURATED);
				} else {
					addToComment("Didn't find name in IPNI.");
				    logger.debug(id);
				    logger.debug(getCurationStatus().toString());
					//access the GNI and try to get the name that is in the lexical group and from IPNI
					Vector<String> resolvedNameInfo = resolveIPNINameInLexicalGroupFromGNI(scientificName);
					
					if(resolvedNameInfo == null || resolvedNameInfo.size()==0){
						//failed to find it in GNI						
						addToComment("Can't find the scientific name and authorship by searching in IPNI or with a match on the canonical form of the name in IPNI by the Global Names verifier.");
					} else {
						//found it in GNI
						String resolvedScientificName = resolvedNameInfo.get(0);
						String resolvedScientificNameAuthorship = resolvedNameInfo.get(1);

						//searching for this name in IPNI again to get the IPNI LSID
						searchResults = plantNameSearch(resolvedScientificName, resolvedScientificNameAuthorship);
						id = handleSearchResults(searchResults);
						if(id == null){
							//failed to find the name got from GNI in the IPNI
							addToComment("Found a name " + resolvedScientificName + " " + resolvedScientificNameAuthorship +" which matches the canonical form of the searched scientific name in IPNI (found by the Global Names verifier), but failed to find this name with its authorship.");
						}else{
							//correct the wrong scientific name or author by searching in both IPNI and GNI
							IPNIlsid = constructIPNILSID(id); 
							addToComment("Updated the scientific name (including authorship) with a name from IPNI found by the Global Names verifier with a match on the canonical form of the original name.  This is likely to represent an alternative form of the authorship than the authorship provided.");
							setCurationStatus(CurationComment.CURATED);
							source = "IPNI/Global Names Verifier";
							result = true;
							
							validatedNameUsage.setScientificName(resolvedScientificName);
							validatedNameUsage.setAuthorship(resolvedScientificNameAuthorship);
							validatedNameUsage.setOriginalAuthorship(toCheck.getOriginalAuthorship());
							validatedNameUsage.setOriginalScientificName(toCheck.getOriginalScientificName());
							validatedNameUsage.setGuid(IPNIlsid);
						}
					}					
				}				
				
			} catch (Exception ex){
				addToComment(ex.getMessage());
				setCurationStatus(CurationComment.UNABLE_DETERMINE_VALIDITY);
			}
			if (!result) { 
				addToComment("No match found in IPNI with failover to the Global Names verifier.");
			}			
		return result;
	}

	@Override
	protected String getServiceImplementationName() {
		return "IPNI";
	}

}
