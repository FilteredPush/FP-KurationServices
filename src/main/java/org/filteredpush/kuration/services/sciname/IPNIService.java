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
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import java.io.IOException;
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
import java.util.Vector;


/**
 * Provides support for scientific name validation against IPNI, the International Plant Names Index,
 * through the IPNI API, with a failover to the IPNI names held by the Global Names verifier (its data 
 * source {@link GNISupportingService#DATA_SOURCE_IPNI}), which also supplies matches on the canonical 
 * form of misspelled names.
 * 
 * @author Lei Dou
 * @author mole
 *
 */
public class IPNIService extends SciNameServiceParent {
	
	private static final Log logger = LogFactory.getLog(IPNIService.class);
	
	private final static String ipniLSIDPrefix = "urn:lsid:ipni.org:names:";

	/** The IPNI API, as used by Kew's pykew client. */
	public static final String IPNI_API_URL = "https://www.ipni.org/api/1/";

	private static final String USER_AGENT = "FP-KurationServices/2.0 (+https://github.com/FilteredPush/FP-KurationServices)";

	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(20))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	/** Infraspecific rank markers, as a regular expression matching one surrounded by spaces. */
	private static final String RANK_MARKERS = " (subsp|ssp|var|subvar|f|forma|subf|nothosubsp|nothovar|convar|prol|lusus|monstr)\\.? ";
	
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
	 * Search IPNI for a scientificName, obtain a list of zero to many matches where the
	 * authorship is an exact match (ignoring spaces), or is a matching abbreviation of the
	 * provided authorship.  Queries the IPNI API ({@value #IPNI_API_URL}); if IPNI can not
	 * be reached, fails over to the IPNI names held by the Global Names verifier.
	 * 
	 * @param taxon the scientific name to check
	 * @param author the author to find amongst the results
	 * @return a list of NameUsage instances on for each case of a matching name and authorship
	 * @throws CurationException if unable to connect with either IPNI or the Global Names verifier.
	 */
	public List<NameUsage> plantNameSearch(String taxon, String author) throws CurationException { 
		List<NameUsage> result = new ArrayList<NameUsage>();
		if (taxon==null || taxon.trim().length()==0) { 
			return result;
		}
		List<String[]> found;
		try { 
			found = searchIPNI(taxon);
		} catch (CurationException e) { 
			logger.warn("IPNI API unavailable, failing over to the Global Names verifier: " + e.getMessage());
			addToComment("IPNI could not be reached (" + e.getMessage() + "), checked the IPNI names held by the Global Names verifier.");
			found = searchIPNIThroughGlobalNames(taxon);
		}
		Iterator<String[]> i = found.iterator();
		while (i.hasNext()) { 
			String[] aName = i.next();
			String foundId = aName[0];
			String foundTaxon = aName[1];
			String foundAuthor = aName[2];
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
			if(     sameName(foundTaxon, taxon) 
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
	 * Search the IPNI API for the names that match a scientific name exactly, ignoring case, 
	 * spacing, and (when the provided name has none) the rank marker of an infraspecific name.  
	 * Suppressed records are left out, and of several records with the same name and authorship 
	 * (IPNI holds some duplicates) only the first is kept.
	 * 
	 * @param taxon the scientific name to search for, without authorship
	 * @return a list of {IPNI id, name, authorship} for each name found, in the order IPNI returned them.
	 * @throws CurationException if IPNI can not be reached or its response not read.
	 */
	public static List<String[]> searchIPNI(String taxon) throws CurationException { 
		String name = taxon.trim().replaceAll("\\s+", " ");
		int words = name.split(" ").length;
		String filter;
		if (words==1) { 
			filter = "f_familial,f_infrafamilial,f_generic,f_infrageneric";
		} else if (words==2 && !name.contains("×")) { 
			filter = "f_specific";
		} else { 
			filter = "f_infraspecific,f_specific";
		}
		String url = IPNI_API_URL + "search?perPage=500"
				+ "&q=" + URLEncoder.encode("scientific name:" + name, StandardCharsets.UTF_8)
				+ "&f=" + URLEncoder.encode(filter, StandardCharsets.UTF_8);
		JSONObject response = getJSON(url);
		List<String[]> result = new ArrayList<String[]>();
		List<String> seen = new ArrayList<String>();
		Object results = response.get("results");
		if (results instanceof JSONArray) { 
			for (Object o : (JSONArray) results) { 
				if (!(o instanceof JSONObject)) { continue; }
				JSONObject record = (JSONObject) o;
				if (!"citation".equals(record.get("recordType")) || Boolean.TRUE.equals(record.get("suppressed"))) { 
					continue;
				}
				String id = stringValue(record.get("id"));
				String foundName = stringValue(record.get("name"));
				String foundAuthor = stringValue(record.get("authors"));
				String key = foundName + "|" + foundAuthor;
				if (id.length()>0 && sameName(foundName, name) && !seen.contains(key)) { 
					seen.add(key);
					result.add(new String[] { id, foundName, foundAuthor });
				}
			}
		}
		return result;
	}

	/**
	 * Look up a name in IPNI by its identifier.
	 * 
	 * @param ipniId an IPNI name identifier, e.g. 295763-1
	 * @return the IPNI record, or null if IPNI has no name with this identifier.
	 * @throws CurationException if IPNI can not be reached or its response not read.
	 */
	public static JSONObject lookupIPNIName(String ipniId) throws CurationException { 
		String id = ipniId.startsWith(ipniLSIDPrefix) ? ipniId.substring(ipniLSIDPrefix.length()) : ipniId;
		return getJSON(IPNI_API_URL + "n/" + URLEncoder.encode(id, StandardCharsets.UTF_8));
	}

	private static JSONObject getJSON(String url) throws CurationException { 
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.header("Accept", "application/json")
				.header("User-Agent", USER_AGENT)
				.timeout(Duration.ofSeconds(30))
				.GET().build();
		try { 
			HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode()==404) { 
				return null;
			}
			if (response.statusCode()!=200) { 
				throw new CurationException("IPNI returned HTTP status " + response.statusCode() + " for " + url);
			}
			Object parsed = new JSONParser().parse(response.body());
			if (!(parsed instanceof JSONObject)) { 
				throw new CurationException("Unexpected response from IPNI for " + url);
			}
			return (JSONObject) parsed;
		} catch (IOException | ParseException e) { 
			throw new CurationException("Unable to query IPNI: " + e.getMessage());
		} catch (InterruptedException e) { 
			Thread.currentThread().interrupt();
			throw new CurationException("Interrupted while querying IPNI");
		}
	}

	private static String stringValue(Object value) { 
		return value==null ? "" : value.toString().trim();
	}

	/**
	 * Compare two scientific names ignoring case and spacing, and ignoring the rank marker of an
	 * infraspecific name if either name lacks one (Quercus alba latiloba matches Quercus alba var. latiloba).
	 */
	static boolean sameName(String aName, String anotherName) { 
		String a = aName.trim().replaceAll("\\s+", " ").toLowerCase();
		String b = anotherName.trim().replaceAll("\\s+", " ").toLowerCase();
		if (a.equals(b)) { 
			return true;
		}
		return a.replaceAll(RANK_MARKERS, " ").trim().equals(b.replaceAll(RANK_MARKERS, " ").trim());
	}

	/**
	 * Failover: the IPNI names held by the Global Names verifier that match a scientific name exactly.
	 */
	private List<String[]> searchIPNIThroughGlobalNames(String taxon) throws CurationException { 
		List<String[]> result = new ArrayList<String[]>();
		List<Integer> sources = new ArrayList<Integer>();
		sources.add(GNISupportingService.DATA_SOURCE_IPNI);
		Iterator<GNISupportingService.Verification> i = GNISupportingService.verify(taxon, sources, true).iterator();
		while (i.hasNext()) { 
			GNISupportingService.Verification match = i.next();
			if (match.isExact()) { 
				result.add(new String[] { ipniIdOf(match), match.getMatchedCanonical(), match.getMatchedAuthorship() });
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
	 * @throws CurationException if unable to connect with either IPNI or the Global Names verifier.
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
