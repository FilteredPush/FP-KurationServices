package org.filteredpush.kuration.util;

import edu.harvard.mcz.nametools.NameUsage;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.kuration.services.sciname.GNISupportingService;
import org.gbif.nameparser.api.ParsedName;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Vector;


/**
 * Validate Scientific Names against GBIF's Checklist Bank web services, with 
 * a failover to validation against the Global Names verifier.
 * 
 * @author Paul J. Morris
 *
 */
public class SciNameServiceUtil {
	
	private static final Log logger = LogFactory.getLog(SciNameServiceUtil.class);

    private static final String GBIF_SERVICE = "https://api.gbif.org/v1";

    /**
     * Largest edit distance between the canonical forms of a name and a fuzzy match 
     * found by the Global Names verifier for the match to be proposed as a correction.
     */
    public static final int MAX_MISSPELLING_EDIT_DISTANCE = 2;

    /**
     * Check to see if a scientific name is an autonym 
     * (trinomial where specific and infraspecific epithets are the same).
     * 
     * @param scientificName to check
     * @return true if autonym, otherwise false.
     */
    public static boolean isAutonym(String scientificName) {
    	ParsedName nameBits = NameParsing.parse(scientificName);
    	return nameBits!=null && nameBits.isAutonym();
    }

   /**
    * Default no-argument constructor.
    */
   public SciNameServiceUtil(){
   }


    /**
     * Compare a scientific name with the name assembled from its atomic parts.
     * 
     * @param scientificName the scientific name
     * @param genus dwc:genus
     * @param subgenus dwc:subgenus
     * @param specificEpithet dwc:specificEpithet
     * @param verbatimTaxonRank dwc:verbatimTaxonRank
     * @param taxonRank dwc:taxonRank
     * @param infraspecificEpithet dwc:infraspecificEpithet
     * @return a map with keys scientificName, curationStatus, comment and source.
     */
    public static HashMap<String, String> checkConsistencyToAtomicField(String scientificName, String genus, String subgenus, String specificEpithet, String verbatimTaxonRank, String taxonRank, String infraspecificEpithet){
        CurationStatus curationStatus = null;
        String comment = "";
        String name = "";
        HashMap<String, String> resultMap = new HashMap <String, String>();

        if (genus != null && !genus.equals("") && specificEpithet != null && !specificEpithet.equals("") && infraspecificEpithet != null && !infraspecificEpithet.equals("")){
            String constructName= genus + " ";

            if (subgenus != null){
                if(!subgenus.equals("")) constructName += subgenus + " ";
            }
            if (!specificEpithet.equals("")) constructName = constructName + specificEpithet + " ";

            if (verbatimTaxonRank != null) constructName = constructName + verbatimTaxonRank + " ";
            else if (taxonRank != null) constructName = constructName + taxonRank + " ";

            constructName = constructName + infraspecificEpithet;

            ParsedName pn = NameParsing.parse(scientificName);
            ParsedName cn = NameParsing.parse(constructName.trim());
            if (pn==null && scientificName!=null && scientificName.trim().length()>0) { 
            	// Hybrids are a likely cause of failure, put this into the output.
                comment = comment + " | Unable to parse scientificName " + scientificName;
            }

            if(cn != null && pn != null && NameParsing.genusOrAbove(pn)!=null && !NameParsing.genusOrAbove(pn).equals(NameParsing.genusOrAbove(cn))){
                //add the following line in order to handle dwc:genus and dwc:subgenus
                //check against the global names verifier to check whether this genus exist
                HashMap<String, String> result2 = SciNameServiceUtil.checkMisspelling(NameParsing.genusOrAbove(pn));
                CurationStatus returnedStatus = new CurationStatus(result2.get("curationStatus"));
                if(returnedStatus.equals(CurationComment.CORRECT) || returnedStatus.equals(CurationComment.CURATED)){
                    pn.setGenus(result2.get("scientificName"));
                    comment = comment + "| Genus in SciName is not consistent to atomic field, genus has been changed to dwc:Genus: \"" + genus + "\"";
                    //todo: need to handle overwritten status
                }else{
                    cn.setGenus(NameParsing.genusOrAbove(pn));
                    comment += " | Genus in SciName is not consistent to atomic field, but dwc:Genus: \"" + genus + "\" cannot be found by the Global Names verifier";
                }
            }

            if(pn == null){
                if(cn == null){
                    curationStatus = CurationComment.UNABLE_DETERMINE_VALIDITY;
                    comment = comment + "| cannot get a valid scientificName from the record";
                } else{
                    curationStatus = CurationComment.CURATED;
                    comment = comment + "| scientificName " + constructName +  " has been constructed from atomic fields";
                    name = constructName;
                }
            }else{
                if(cn != null && NameParsing.canonical(pn).equals(NameParsing.canonical(cn))){
                    curationStatus = CurationComment.CORRECT;
                    comment = comment + "| scientificName is consistent with atomic fields";
                    name = NameParsing.canonical(pn);
                } else{
                    if(cn != null){
                        curationStatus = CurationComment.UNABLE_CURATED;
                        comment = comment + "| scientificName is inconsistent with atomic fields";
                        name = null;
                    }else{
                        curationStatus = CurationComment.UNABLE_DETERMINE_VALIDITY;
                        name =  scientificName;
                    }
                }
            }

        }else{
            curationStatus = CurationComment.UNABLE_DETERMINE_VALIDITY;
            if (scientificName==null || scientificName.trim().length()==0) { 
                comment = "No scientific name was provided in either the scientific name or atomic fields.";
            } else { 
                comment = "Atomic fields for scientific name are blank, nothing to compare with scientific name.";
            }
            name =  scientificName;
        }

        resultMap.put("scientificName", name);
        resultMap.put("curationStatus", curationStatus.toString());
        resultMap.put("comment", comment);
        resultMap.put("source", null);
        return resultMap;
    }

    /**
     * Search for potential scientific name matches with the Global Names verifier, in any of
     * its data sources.  An exact match on the canonical form of the name is reported as CORRECT,
     * a fuzzy match at the same rank within {@link #MAX_MISSPELLING_EDIT_DISTANCE} as CURATED with
     * the matched name, anything else as UNABLE_CURATED.
     * 
     * @param name scientific name to look for.
     * @return a hashmap with keys scientificName (null if no match was found), curationStatus and comment.
     */
    public static HashMap<String,String> checkMisspelling (String name){

    	logger.debug("Checking " + name + " against the global names verifier.");

        HashMap<String, String> resultMap = new HashMap <String, String>();
        GNISupportingService.Verification match = null;
        try {
        	match = GNISupportingService.verifyBest(name, Collections.emptyList());
        } catch (CurationException e) {
        	logger.error(e.getMessage());
        	resultMap.put("scientificName", null);
        	resultMap.put("curationStatus", CurationComment.UNABLE_DETERMINE_VALIDITY.toString());
        	resultMap.put("comment", " | cannot get a result from the Global Names verifier: " + e.getMessage());
        	return resultMap;
        }

        if (match == null) {
        	resultMap.put("scientificName", null);
        	resultMap.put("curationStatus", CurationComment.UNABLE_CURATED.toString());
        	resultMap.put("comment", " | the provided name cannot be found by the Global Names verifier");
        	return resultMap;
        }

        String comment;
        CurationStatus curationStatus;
        String resolvedName = match.getMatchedCanonical();
        if (match.isExact()) { 
        	comment = " | The provided name: " + name + " has a match in " + match.getDataSourceTitle() + " found by the Global Names verifier";
        	curationStatus = CurationComment.CORRECT;
        } else if (match.isFuzzy() && match.getEditDistance() <= MAX_MISSPELLING_EDIT_DISTANCE && sameRank(name, resolvedName)) {
        	comment = " | The provided name: " + name + " is misspelled, changed to " + resolvedName + " (found in " + match.getDataSourceTitle() + " by the Global Names verifier)";
        	curationStatus = CurationComment.CURATED;
        } else { 
        	comment = " | The provided name: " + name + " cannot be found by the Global Names verifier";
        	curationStatus = CurationComment.UNABLE_CURATED;
        	resolvedName = null;
        }

        resultMap.put("scientificName", resolvedName);
        resultMap.put("curationStatus", curationStatus.toString());
        resultMap.put("comment", comment);
        return resultMap;
    }

    /**
     * Test whether two names parse to the same rank, or whether the second is the species
     * of which the first is an infraspecific name with the same terminal epithet.
     */
    private static boolean sameRank(String name, String otherName) { 
    	ParsedName iparse = NameParsing.parse(name);
    	ParsedName oparse = NameParsing.parse(otherName);
    	if (iparse==null || oparse==null || iparse.getRank()==null || oparse.getRank()==null) { 
    		return false;
    	}
    	if (iparse.getRank().equals(oparse.getRank())) { 
    		return true;
    	}
    	if (iparse.getRank().isInfraspecific() && oparse.getRank().isSpeciesOrBelow() && !oparse.getRank().isInfraspecific()) { 
    		return iparse.getInfraspecificEpithet()!=null && iparse.getInfraspecificEpithet().equals(oparse.getSpecificEpithet());
    	}
    	return false;
    }


    public static String getValFromKey(JSONObject json, String key) {
        if (json==null || json.get(key)==null) {
            return "";
        } else {
            return json.get(key).toString();
        }
    }


   /**
    * Resolve a taxon name with the GBIF checklist bank service: http://ecat-dev.gbif.org/api/clb
    *
    * @param taxon to check
    * @param author to check
    * @param rank one letter rank code for the gbif service rank constraint.
    * @param kingdom for the taxon
    * @param phylum for the taxon
    * @param tclass class for the taxon
    * @param order for the taxon
    * @param family for the taxon
    * @param datasetKey to use
    * @return the GBIF ChecklistBank ID for the name if found, otherwise null.
    * //@throws ptolemy.kernel.util.CurrationException
    */
   public static HashMap<String, String> checklistBankNameSearch(String taxon, String author, String rank, String kingdom, String phylum, String tclass, String order, String family, String datasetKey) {

        CurationStatus curationStatus = CurationComment.CORRECT;
        String comment = null;
        String resultName = null;
        String resultAuthor = null;
        HashMap<String, String> resultMap = new HashMap <String, String>();
       //todo: add dataset selection code
       //taxon = "Amaranthus retroflexus";

       //for selecting one result in a good dataset
      // HashSet<String> authoritativeDatasets = new HashSet<String>();
       //authoritativeDatasets.add("2d59e5db-57ad-41ff-97d6-11f5fb264527");    //WORMS
      // authoritativeDatasets.add("046bbc50-cae2-47ff-aa43-729fbf53f7c5");    //IPNI
       //authoritativeDatasets.add("bf3db7c9-5e5d-4fd0-bd5b-94539eaf9598");    //INDEXFUNGORUM
      // authoritativeDatasets.add("7ddf754f-d193-4cc9-b351-99906754a03b");    //Catalog of Life
       // authoritativeDatasets.add("d7dddbf4-2cf0-4f39-9b2a-bb099caae36c ");  //backbone


       //String key = searchBackbone(taxon);
       //todo: need to handle result in multiple datsets
       HashSet<NameUsage> nameUsageSet = fetchTaxonToUsage(taxon, datasetKey);

       if (nameUsageSet.size() < 1){
           //System.out.println("No match");
           resultMap.put("scientificName", null);
           resultMap.put("curationStatus", CurationComment.UNABLE_DETERMINE_VALIDITY.toString());
           resultMap.put("comment", "| Can't determine validity due to empty results");
           return resultMap;
       } else{
           ////////////////////start of resolveHomonyms  /////////////////////////
           if (nameUsageSet.size() > 1){ //homonyms
               HashSet<NameUsage> deletingNameSet = new HashSet<NameUsage>();
               for (NameUsage name : nameUsageSet)  {

                   //System.out.println("name.getScientificName() = " + name.getScientificName());
                   //System.out.println("name.getAuthorship() = " + name.getAuthorship());
                   //System.out.println("author = " + author);

                   //check Hemihomonyms and higher taxon
                   boolean keepGoing = true;
                   if (rank != null){
                       if (!name.getRank().equals(rank)) keepGoing = false;
                   }
                   if (keepGoing && kingdom != null) {
                       if (!name.getKingdom().equals(kingdom)) keepGoing = false;
                   }
                   if (keepGoing && phylum != null){
                       if (!name.getPhylum().equals(phylum)) keepGoing = false;
                   }
                   if (keepGoing && tclass != null){
                       if (!name.getTclass().equals(tclass)) keepGoing = false;
                   }
                   if (keepGoing && order != null){
                       if (!name.getOrder().equals(order)) keepGoing = false;
                   }
                   if (keepGoing && family != null){
                       if (!name.getFamily().equals(family)) keepGoing = false;
                   }
                   //System.out.println("keepGoing = " + keepGoing);
                   if (keepGoing && author != null){   //todo: may need better algorithm for matching two authorship
                       if (!name.getAuthorship().contains(author) &&
                               !author.contains(name.getAuthorship())) keepGoing = false;
                   }

                   //System.out.println("check: " + !name.getAuthorship().contains(author));
                   //System.out.println("keepGoing = " + keepGoing);


                   //adding the nameUsage not matching the working taxon
                   if(!keepGoing) deletingNameSet.add(name);

               }

               //after enumerating all the names, check whether solved or not
               //still not unique
               if (nameUsageSet.size() - deletingNameSet.size() > 1){
                   curationStatus = CurationComment.UNABLE_CURATED;
                   comment = comment + " | homonyms detected but cannot be resolved";
                   nameUsageSet = null;
               }else{   //already unique
                   //curationStatus = CurationComment.CURATED;
                   comment = comment + " | homonyms resolved ";
                   //System.out.println("deletingNameSet.size() = " + deletingNameSet.size());
                   //System.out.println("originalSet.size() = " + originalSet.size());
                   nameUsageSet.removeAll(deletingNameSet); //remove all the badNames
                   //System.out.println("originalSet.size() = " + originalSet.size());
                   if (nameUsageSet.size() == 0){
                       curationStatus = CurationComment.UNABLE_DETERMINE_VALIDITY;
                       comment = comment + " | homonyms detected but none of the results matches the record";
                       nameUsageSet = null;
                   }
                }
           }
           /////////////end of resolveHomonyms////////////////////

           if(nameUsageSet == null){  //cannot solve homonyms
               comment = comment + " | Cannot solve homonyms";
               resultMap.put("scientificName", null);
               resultMap.put("curationStatus", CurationComment.UNABLE_DETERMINE_VALIDITY.toString());
               resultMap.put("comment", comment);
               return resultMap;
           }else{  //solved homonyms
        	   for (NameUsage name : nameUsageSet){
        		   //first get the name form the result

        		   logger.debug(name.getAcceptedName());            	   
        		   logger.debug(name.getAcceptedAuthorship());            	   
        		   logger.debug(name.getScientificName());            	   
        		   logger.debug(name.getAuthorship()); 

        		   boolean isSynonyms = name.getSynonyms();
        		   if (isSynonyms){
        			   try{
        				   Vector<String> nameBits = GNISupportingService.parseName(name.getAcceptedName());
        				   if (nameBits.size()==2) {
        					   //todo check whether the match is senior or junior synonyms?
        					   resultName = nameBits.get(0);
        					   resultAuthor = nameBits.get(1);
        					   curationStatus = CurationComment.CURATED;
        					   comment = comment + " | found synonyms and synonyms have been resolved";
        				   }else{
        					   throw new CurationException("can't solve synonyms");
        				   }
        			   }catch (CurationException e){
        				   comment = comment + " | found synonyms but can't parse accepted name";
        				   resultMap.put("scientificName", null);
        				   resultMap.put("curationStatus", CurationComment.UNABLE_DETERMINE_VALIDITY.toString());
        				   resultMap.put("comment", comment);
        				   return resultMap;
        			   }

        		   } else{
        			   resultName = name.getCanonicalName();
        			   resultAuthor = name.getAuthorship();
        		   }
        		   /*
                   System.out.println("taxon = " + taxon);
                   System.out.println("author = " + author);
                   System.out.println("validatedAuthor = " + resultAuthor);
                   System.out.println("validatedScientificName = " + resultName);
                   System.out.println("curationStatus = " + curationStatus);

                   if (resultAuthor.trim().equals(author) && resultName.trim().equals(taxon)){
                       curationStatus = CurationComment.CORRECT;
                       comment = comment + " | The original SciName and Authorship are valid after checking with GBIF checklist bank";
                   }else{
                       resultName = name.getCanonicalName();
                       resultAuthor = name.getAuthorship();
                       curationStatus = CurationComment.CURATED;
                       comment = comment + " | Curated by searching GBIF checklist bank API";
                   }
        		    */

        		   resultMap.put("scientificName", resultName);
        		   resultMap.put("author", resultAuthor);
        		   resultMap.put("curationStatus", curationStatus.toString());
        		   resultMap.put("comment", comment);
        		   resultMap.put("guid", Integer.toString(name.getKey()));
        		   return resultMap;
        	   }
           }
       }
       System.out.println("something wrong...");
       return null;
   }



    private static HashSet fetchTaxonToUsage(String taxon, String targetChecklist) {
        HashSet<NameUsage> nameUsageSet = new HashSet<NameUsage>();
        StringBuilder result = new StringBuilder();
        String datasetKey = "";
        if (targetChecklist!=null) {
            datasetKey = "datasetKey=" + targetChecklist;
        }
        URL url = null;
        try {
            url = new URL(GBIF_SERVICE + "/species?name=" + URLEncoder.encode(taxon, StandardCharsets.UTF_8) + "&limit=100&" + datasetKey);
            //System.out.println("url.toString() = " + url.toString());
            URLConnection connection = url.openConnection();

            String line;
            BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
            while((line = reader.readLine()) != null) {
                result.append(line);
            }
            //System.out.println("result = " + result.toString());
        } catch (IOException e) {
            // TODO Auto-generated catch block
            System.out.println("---sciNameServiceUtil---");
            logger.error(e.getMessage(),e);
            System.out.println("url = " + url.toString());
            System.out.println("========================");
        }
        //start parsing
        JSONParser parser=new JSONParser();
        try {
            JSONArray array = new JSONArray();
            try {
                JSONObject o = (JSONObject)parser.parse(result.toString());
                if (o.get("results")!=null) {
                    array = (JSONArray)o.get("results");
                } else {
                    // array = (JSONArray)parser.parse(json);
                    System.out.println("no result in json object");
                }
            } catch (ClassCastException e) {
            	logger.debug(e.getMessage(), e);
            }

            Iterator i = array.iterator();
            while (i.hasNext()) {
                JSONObject obj = (JSONObject)i.next();
                //System.out.println(obj.toJSONString());
                NameUsage name = new NameUsage(obj);
                //System.out.println("name = " + name.getCanonicalName());
                //System.out.println("targetName = " + taxon);
                //System.out.println("name = " + name.getAuthorship());
                //System.out.println("name.getDatasetKey() = " + name.getDatasetKey());
                // if (name.getCanonicalName().equals(taxon)) {
                //return name;
                nameUsageSet.add(name);

            }

        } catch (ParseException e) {
            logger.debug(e.getMessage(), e);
        }   catch (Exception e){
        	logger.error("parsing error url = " + url.toString());
        	logger.error(e.getMessage());
        }
        return nameUsageSet;
    }


}
