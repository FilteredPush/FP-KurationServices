package org.filteredpush.kuration.services;


import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.rdf.model.StmtIterator;
import org.apache.jena.shared.JenaException;
import org.filteredpush.kuration.interfaces.IInternalDateValidationService;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.kuration.util.CurationException;
import org.filteredpush.qc.date.DateOrderException;
import org.filteredpush.qc.date.EmptyDateException;
import org.filteredpush.qc.date.LocalDateInterval;
import org.filteredpush.qc.date.util.DateUtils;
import org.kurator.akka.data.CurationStep;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.TemporalAccessor;
import java.util.HashMap;
import java.util.List;
import java.util.Vector;

//TODO: cache mechanism is not finished
/**
 * Check collecting dates for internal consistency and consistency with known collector birth/death
 * records (from the Harvard University Herbaria list of botanists).
 *
 * @author Tianhong Song
 * @author mole
 *
 */
public class InternalDateValidationService extends BaseCurationService implements IInternalDateValidationService {

	private static final Log logger = LogFactory.getLog(InternalDateValidationService.class);

	/** The Harvard University Herbaria botanist service, returning RDF/XML for a name. */
	public static final String HUH_BOTANIST_URL = "https://kiki.huh.harvard.edu/databases/rdfgen.php?query=agent&name=";

	private static final String BIO_BIRTH = "http://purl.org/vocab/bio/0.1/Birth";
	private static final String BIO_DEATH = "http://purl.org/vocab/bio/0.1/Death";
	private static final String BIO_DATE = "http://purl.org/vocab/bio/0.1/date";

	/** ISO dates (yyyy-MM-dd) and yyyy/MM/dd. */
	private static final DateTimeFormatter EVENT_DATE_FORMAT = new DateTimeFormatterBuilder()
			.appendOptional(DateTimeFormatter.ofPattern("uuuu-MM-dd"))
			.appendOptional(DateTimeFormatter.ofPattern("uuuu/MM/dd"))
			.toFormatter().withResolverStyle(ResolverStyle.STRICT);

	/** Formats accepted for dcterms:modified, as dates or date times. */
	private static final DateTimeFormatter[] MODIFIED_FORMATS = {
			DateTimeFormatter.ofPattern("uuuu/MM/dd").withResolverStyle(ResolverStyle.STRICT),
			DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT),
			DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss[.SSS]").withResolverStyle(ResolverStyle.STRICT),
			DateTimeFormatter.ISO_DATE_TIME
	};

    private static boolean useCache = true;
    HashMap<String, LocalDateInterval> eventDateCache = new HashMap<String, LocalDateInterval>();

	private File cacheFile = null;

    private String correctEventDate = "";

	private HashMap<String,Vector<String>> authoritativeFloweringTimeMap = null;
	private static final String ColumnDelimiterInCacheFile = "\t";

	public InternalDateValidationService() {
		super();
		initDate(new CurationStep("InternalDateValidaionService: Not initialized properly.", new HashMap<String, String>()));
	}

	private void initDate(CurationStep curationStep) {
		initBase(curationStep);
        correctEventDate = null;
	}

	public void validateDate(String eventDate, String verbatimEventDate, String startDayOfYear, String year, String month, String day, String modified, String collector) {
		HashMap<String, String> initialValues = new HashMap<String, String>();
		initialValues.put("eventDate", eventDate);
		initialValues.put("year", year);
		initialValues.put("month", month);
		initialValues.put("day", day);
		initDate(new CurationStep("Validate Collecting Event Date: check dwc:eventDate against dates of birth/death for collector name in some service, and compare with year/month/day terms. ", initialValues));

		boolean gotFilledIn  = false;
        correctEventDate = null;
		setCurationStatus(CurationComment.CORRECT);
        addToServiceName("eventDate:" + eventDate + "#");
        addToServiceName("year:" + year + "#");
        addToServiceName("month:" + month + "#");
        addToServiceName("day:" + day + "#");
        this.addInputValue("eventDate", eventDate);
        this.addInputValue("year", year);
        this.addInputValue("month", month);
        this.addInputValue("day", day);

        if (eventDate==null || eventDate.trim().length()==0) {
        	// TODO: Support endDayOfYear
        	String endDayOfYear = null;
        	eventDate = DateUtils.createEventDateFromParts(verbatimEventDate, startDayOfYear, endDayOfYear, year, month, day);
        	if (eventDate!=null && eventDate.trim().length() >0) {
        		setCurationStatus(CurationComment.FILLED_IN);
        		correctEventDate = eventDate;
        		addToComment("Constructed event date from atomic parts");
        		gotFilledIn = true;
        	}
        }

        if (eventDate!=null && (eventDate.length()==4 || eventDate.length()==7 )) {
        	LocalDateInterval interval = DateUtils.extractDateInterval(eventDate);
        	if (interval==null) {
               addToComment("eventDate appeared to contain an interval but no interval parsed from: [" + eventDate + "]");
        	   logger.debug("eventDate appears as interval, but doesn't parse as such: " + eventDate);
        	} else {
        	   eventDate = interval.getStartDate().toString() + "/" + interval.getEndDate().toString();
        	   correctEventDate = eventDate;
        	   setCurationStatus(CurationComment.CURATED);
               addToComment("expanded event date to a date range");
        	}
        }

        if (eventDate==null) {
        	setCurationStatus(CurationComment.UNABLE_DETERMINE_VALIDITY);
        	addToComment("Unable to find a date to check.");
        }

        LocalDate consesEventDate = parseDate(eventDate, verbatimEventDate, startDayOfYear, year, month, day, modified);
        if(consesEventDate != null){
        	logger.debug(consesEventDate.toString());

            if (collector == null || collector.equals("")){
                addToComment("collector name is not available");
            }else{
            	if (DateUtils.isRange(eventDate)) {
            	   checkAgentAuthorities(eventDate, collector);
            	} else {
            	   checkAgentAuthorities(consesEventDate.toString(), collector);
            	}
            	if (gotFilledIn) {
            		this.setCurationStatus(CurationComment.FILLED_IN);
            	}
            }
        }
    }

	/**
	 * Look up the life span of a collector, through the cache if in use.
	 */
	private LocalDateInterval lookupLifeSpan(String collector) {
		LocalDateInterval lifeSpan;
		if(useCache && eventDateCache.containsKey(collector)){
			lifeSpan = eventDateCache.get(collector);
		}else{
			lifeSpan = this.lookUpHarvardBotanist(collector);
			if(useCache) eventDateCache.put(collector, lifeSpan);
		}
		return lifeSpan;
	}

	/**
	 * Check to see if an event date lies inside an agent's lifetime.
	 *
	 * @param eventString event date as a string
	 * @param collector to check to see if the event date lies inside a known lifetime
	 * @return true if the event lies inside or overlaps lifetime of the collector, false if the event
	 * lies outside the lifetime of the collector, null if check could not be made.
	 */
	public Boolean checkAgentAuthorities(String eventString, String collector) {
		Boolean result = null;
		Boolean correctionProposed = false;
	    String lifeYears = "";
		if (DateUtils.isRange(eventString)) {
		    LocalDateInterval eventInterval = DateUtils.extractDateInterval(eventString);
		    if (eventInterval!=null) {
		    	// TODO: Check if collecting event date was before collector was 10 years old.
		       LocalDateInterval lifeSpan = lookupLifeSpan(collector);
		       if (lifeSpan!=null) {
		    	   result = lifeSpan.overlaps(eventInterval);
		    	   lifeYears = Integer.toString(lifeSpan.getStartDate().getYear()) + "-" + Integer.toString(lifeSpan.getEndDate().getYear());
		       }
		       if (result==null) {
		    	   lifeSpan = this.lookupEntomologist(collector);
		           if (lifeSpan!=null) {
		    	      result = lifeSpan.overlaps(eventInterval);
		    	      lifeYears = Integer.toString(lifeSpan.getStartDate().getYear()) + "-" + Integer.toString(lifeSpan.getEndDate().getYear());
		           }
		       }
		       if (result!=null && result) {
		    	   LocalDate startDate = eventInterval.getStartDate();
		    	   if (eventInterval.getStartDate().isBefore(lifeSpan.getStartDate())) {
		    		   // Propose truncation
		    		   setCurationStatus(CurationComment.CURATED);
                       addToComment("eventDate partially overlaps and starts before the life span of the collector, proposing truncation ");
                       correctionProposed = true;
                       correctEventDate = lifeSpan.getStartDate().plusYears(10).toString() + "/" + eventInterval.getEndDate().toString();
		    	       startDate = lifeSpan.getStartDate().plusYears(10);
		    	   }
		    	   if (eventInterval.getEndDate().isAfter(lifeSpan.getEndDate())) {
		    		   // Propose truncation
		    		   setCurationStatus(CurationComment.CURATED);
                       addToComment("eventDate partially overlaps and ends after the life span of the collector, proposing truncation ");
                       correctionProposed = true;
                       LocalDate endDay = lifeSpan.getEndDate();
                       if (endDay.getDayOfYear()==1) {
                    	   // if january 1, probably unknown day, move to dec 31.
                          endDay = endDay.plusYears(1).minusDays(1);
                       }
                       correctEventDate = startDate.toString() + "/" + endDay.toString();
		    	   }
		       }
		    }
		} else {
			LocalDate eventDate = DateUtils.extractDate(eventString);
			if (eventDate!=null) {
				LocalDateInterval eventDay = null;
				try {
					eventDay = new LocalDateInterval(eventDate);
				} catch (EmptyDateException e) {
					logger.debug(e.getMessage());
				}
				LocalDateInterval lifeSpan = lookupLifeSpan(collector);
			    if (lifeSpan!=null) {
			    	   result = lifeSpan.contains(eventDay);
			    }
			    if (result==null) {
			        lifeSpan = this.lookupEntomologist(collector);
			        if (lifeSpan!=null) {
			    	      result = lifeSpan.contains(eventDay);
			        }
			    }
			}
		}
		if (result!=null) {
		   if (result) {
			   if (!correctionProposed) {
			       if (!getCurationStatus().equals(CurationComment.FILLED_IN)) {
			    	   setCurationStatus(CurationComment.CORRECT);
			       }
                   addToComment("eventDate falls inside the life span of the collector " + lifeYears);
                   logger.debug(getComment());
			   }
		   } else {
			   setCurationStatus(CurationComment.UNABLE_CURATED);
              addToComment("eventDate " + eventString +" falls outside the life span of the collector " + collector + " " + lifeYears);
              logger.debug(getComment());
		   }
		} else {
		   // no match or problem getting a match
		   // Since collector data is sparse, don't assert invalidity based on not being able to find a collector.
           addToComment("Unable to lookup a lifespan for the collector " + collector);
		}
		return result;
	}

    public void validateDate(String eventDate, String collector, String latitude, String longitude) {
        //todo: in order to avoid another level of interface
    }

    public void setCacheFile(String file) throws CurationException {
        useCache = true;
        initializeCacheFile(file);
        importFromCache();
    }


	public String getCorrectedDate() {
		return correctEventDate;
	}

	public void flushCacheFile() throws CurationException {
	}

    @Override
    public List<List> getLog() {
        return null;
    }

    public void setUseCache(boolean use) {
        useCache = use;
        authoritativeFloweringTimeMap = new HashMap<String,Vector<String>>();
    }

	private void initializeCacheFile(String fileStr) throws CurationException {
		cacheFile = new File(fileStr);

		if(!cacheFile.exists()){
			try {
				//If it's the first time to use the cached file and the file doesn't exist now, then create one
				FileWriter writer = new FileWriter(fileStr);
				writer.close();
			} catch (IOException e) {
				throw new CurationException(getClass().getName()+" failed since the specified data cache file of "+fileStr+" can't be opened successfully for "+e.getMessage());
			}
		}

		if(!cacheFile.isFile()){
			throw new CurationException(getClass().getName()+" failed since the specified data cache file "+fileStr+" is not a valid file.");
		}
	}

	private void importFromCache() throws CurationException {
		authoritativeFloweringTimeMap = new HashMap<String,Vector<String>>();

		try (BufferedReader phenologyFileReader = new BufferedReader(new FileReader(cacheFile))) {
			String strLine = phenologyFileReader.readLine();
			while(strLine!=null){
				String[] info = strLine.split(ColumnDelimiterInCacheFile,-1);
				if(info.length!=3){
					throw new CurationException(getClass().getName()+" failed since the authoritative file "+cacheFile.toString()+" is invalid at "+strLine);
				}
				String taxon = info[0].trim().toLowerCase();
				String floweringTime = info[1].trim();
				authoritativeFloweringTimeMap.put(taxon, getMonthVector(floweringTime));

				strLine = phenologyFileReader.readLine();
			}
		} catch (FileNotFoundException e) {
			throw new CurationException(getClass().getName()+" failed to find the phenology authoritative file "+cacheFile.toString()+" for "+e.getMessage());
		} catch (IOException e) {
			throw new CurationException(getClass().getName()+" failed to read the phenology authoritative file "+cacheFile.toString()+" for "+e.getMessage());
		}
	}

	private Vector<String> getMonthVector(String flowerTimeStr){
		Vector<String> monthVector = new Vector<String>();
		String [] monthArray = flowerTimeStr.split(";");
		for(int i=0;i<monthArray.length;i++){
			monthVector.add(monthArray[i].trim());
		}
		return monthVector;
	}

	/**
	 * Parse a date in yyyy-MM-dd or yyyy/MM/dd form.
	 *
	 * @throws DateTimeException if the string is not such a date
	 */
	private static LocalDate parseEventDate(String date) {
		TemporalAccessor parsed = EVENT_DATE_FORMAT.parse(date.trim());
		return LocalDate.from(parsed);
	}

	/**
	 * Parse a modified date, a date or a date time in one of {@link #MODIFIED_FORMATS}.
	 *
	 * @return the date, or null if it could not be parsed.
	 */
	private static LocalDate parseModified(String modified) {
		for (DateTimeFormatter format : MODIFIED_FORMATS) {
			try {
				return LocalDate.from(format.parse(modified.trim()));
			} catch (DateTimeException e) {
				// try the next format
			}
		}
		return null;
	}

    //////////////////////////////////
    /**
     * Find a single date for an event from its event date or its atomic parts, checking them for consistency
     * with each other and with the modified date.
     *
     * @param eventDate dwc:eventDate
     * @param verbatimEventDate dwc:verbatimEventDate
     * @param startDayOfYear dwc:startDayOfYear
     * @param year dwc:year
     * @param month dwc:month
     * @param day dwc:day
     * @param modified dcterms:modified
     * @return the date of the event (the start date of a range), or null if none could be found
     *   or the values are inconsistent.
     */
    public LocalDate parseDate (String eventDate, String verbatimEventDate, String startDayOfYear, String year, String month, String day, String modified) {
        LocalDate parsedEventDate = null;      //also for consensus date
        LocalDate constructedDate = null;

        // check to see if event date is a range.
        boolean isRange = false;
        if (eventDate!=null) {
        String[] dateBits = eventDate.split("/");
        if (dateBits!=null && dateBits.length==2) {
        	//probably a range.
        	try {
        	   LocalDate startDate = parseEventDate(dateBits[0]);
        	   LocalDate endDate = parseEventDate(dateBits[1]);
        	   if (startDate.isAfter(endDate)) {
                   addToComment("Event date ("+eventDate+") appears to be a range, but the start date is after the end date.");
                   setCurationStatus(CurationComment.UNABLE_CURATED);
                   return null;
        	   }
               addToComment("Event date ("+eventDate+") appears to be a range, treating the start date as the event date.");
        	   parsedEventDate = startDate;
        	   isRange = true;
        	} catch (Exception e) {
                 addToComment("Event date ("+eventDate+") appears to be a range, but can't parse out the start and end dates.");
        	}
        }
        }

        if (parsedEventDate==null) {
        	if (eventDate==null) {
        		addToComment("eventDate is null?");
        	} else if (eventDate.length() == 0) {
        		addToComment("eventDate is empty");
        	} else {
        		try{
        			parsedEventDate = parseEventDate(eventDate);
        		} catch(DateTimeException e){
        			addToComment("not encoded format for date: " + eventDate);
        		}
        	}
        }

        try{
        	if (!DateUtils.isEmpty(year)) { Integer.parseInt(year); }
        	if (!DateUtils.isEmpty(month)) { Integer.parseInt(month); }
        	if (!DateUtils.isEmpty(day)) { Integer.parseInt(day); }
            constructedDate = DateUtils.extractDate(DateUtils.createEventDateFromParts(null, null, null, year, month, day));
            if (constructedDate==null) {
                addToComment("Unable to construct eventDate from atomic fields.");
            }
        }catch (NumberFormatException e) {
            addToComment("can't construct eventDate from atomic fields: string casting error");
            constructedDate = null;
        }catch (DateTimeException e) {
            //can't construct eventDate
            addToComment("can't construct eventDate from atomic fields: parsing error");
            constructedDate = null;
        }

        //second, compare in different cases
        if (parsedEventDate == null && constructedDate == null && !isRange ){
            setCurationStatus(CurationComment.UNABLE_DETERMINE_VALIDITY);
            addToComment("Can't get a valid eventDate from the record");
            return null;
        }else if (parsedEventDate != null && constructedDate == null){
            if (!parsedEventDate.toString().equals(eventDate) && !DateUtils.isRange(eventDate)) {
                setCurationStatus(CurationComment.CURATED);
                addToComment("eventDate:" + eventDate + " has been formatted to ISO format: " + parsedEventDate.toString() +".");
                correctEventDate=parsedEventDate.toString();
            }else{
            	if (DateUtils.isRange(eventDate)) {
                   addToComment("eventDate is range in ISO format");
            	} else {
                   addToComment("eventDate is in ISO format");
            	}
            }
            //todo: status will be overwritten if inconsistent, needs to be preserved?
        }else if (parsedEventDate == null && constructedDate != null){
            setCurationStatus(CurationComment.FILLED_IN);
            addToComment("EventDate is constructed from atomic fields");
            parsedEventDate = constructedDate;
            correctEventDate=parsedEventDate.toString();
        }else{
            //if two dates don't conform, use startDayOfYear to distinguish
            if(constructedDate!=null && !parsedEventDate.isEqual(constructedDate)){
                if(startDayOfYear != null){
                    int startDayInt = Integer.parseInt(startDayOfYear);
                    if (startDayInt > 0) {
                    	if (constructedDate.getDayOfYear() == startDayInt) {
                    		parsedEventDate = constructedDate;
                    		setCurationStatus(CurationComment.CURATED);
                    		addToComment("found and solved internal inconsistency with constructed date");
                            correctEventDate=parsedEventDate.toString();
                    	}else if (parsedEventDate.getDayOfYear() != startDayInt){
                    		setCurationStatus(CurationComment.UNABLE_CURATED);
                    		addToComment("Internal inconsistency: startDayOfYear:" + startDayInt + " and eventDate:" + parsedEventDate.toString() + " don't conform.");
                    		return null;
                    	}else if((parsedEventDate.getDayOfYear() == startDayInt)) {
                    		setCurationStatus(CurationComment.CORRECT);
                    		addToComment("found and solved internal inconsistency with original date");
                    	}
                    }
                }else{
                    setCurationStatus(CurationComment.UNABLE_CURATED);
                    addToComment("Internal inconsistency: EventDate:" + parsedEventDate.toString() + " doesn't conform to constructed date:" + constructedDate);
                    return null;
                }
            }else{
                setCurationStatus(CurationComment.CORRECT);
                addToComment("eventDate is consistent with atomic fields");
            }
        }

        //compare with other dates

        if(modified != null && !modified.isEmpty() && parsedEventDate != null){
        	LocalDate modifiedDate = parseModified(modified);
        	if (modifiedDate==null) {
                //can't format modified date
                addToComment("cannot parse modified date");
        	} else if (parsedEventDate.isAfter(modifiedDate)) {
                setCurationStatus(CurationComment.UNABLE_CURATED);
                addToComment("Internal inconsistent: EventDate:" + parsedEventDate.toString() + " occurs after modified date:" + modifiedDate.toString() + ".");
                return null;
            } else{
                addToComment("eventDate is consistent with modified date");
            }
        }
        return parsedEventDate;
    }

    /**
     * Read the RDF description of a botanist from the Harvard University Herbaria botanist service.
     *
     * @param collector the name to look up
     * @return the model read, empty if nothing was found or the service could not be read
     */
    private Model readHarvardBotanist(String collector) {
    	String url = HUH_BOTANIST_URL + URLEncoder.encode(collector, StandardCharsets.UTF_8).replace("+", "%20");
    	Model model = ModelFactory.createDefaultModel();
    	logger.debug("url = " + url);
    	try {
    	    model.read(url);
    	} catch (JenaException e) {
    		if (e.getCause()!=null && e.getCause() instanceof ConnectException) {
    			// try again
    			try {
					Thread.sleep(500);
				} catch (InterruptedException e1) {
					Thread.currentThread().interrupt();
				}
    			try {
    		       model.read(url);
    			} catch (JenaException ex) {
    				logger.error(ex.getMessage());
    			}
    		} else {
    			logger.error(e.getMessage());
    		}
    	}
    	return model;
    }

    /**
     * Obtain the birth and death dates (as strings) from the RDF description of a botanist.
     *
     * @return an array of the birth date and death date, either may be null.
     */
    private static String[] birthAndDeath(Model model) {
    	//use object to find subject
    	StmtIterator nis = model.listStatements();
    	Resource birthSubject = null;
    	Resource deathSubject = null;
    	while (nis.hasNext()){
    		Statement stmt = nis.next();
    		if (stmt.getObject().toString().equals(BIO_BIRTH)){
    			birthSubject = stmt.getSubject();
    		}else if (stmt.getObject().toString().equals(BIO_DEATH)) {
    			deathSubject = stmt.getSubject();
    		}
    	}
    	//use subject and predicate to find object
    	StmtIterator nis2 = model.listStatements();
    	String birthDate = null;
    	String deathDate = null;
    	while (nis2.hasNext()){
    		Statement stmt = nis2.next();
    		if (stmt.getSubject().equals(birthSubject) && stmt.getPredicate().toString().equals(BIO_DATE)){
    			birthDate = stmt.getObject().isLiteral() ? stmt.getObject().asLiteral().getLexicalForm() : stmt.getObject().toString();
    			logger.debug("birthDate = " + birthDate);
    		}else if (stmt.getSubject().equals(deathSubject) && stmt.getPredicate().toString().equals(BIO_DATE)) {
    			deathDate = stmt.getObject().isLiteral() ? stmt.getObject().asLiteral().getLexicalForm() : stmt.getObject().toString();
    			logger.debug("deathDate = " + deathDate);
    		}
    	}
    	return new String[] { birthDate, deathDate };
    }

    /**
     * Depricated method, check if date is within collector's lifespan.
     *
     * @param eventDate to check
     * @param collector to check
     * @return true if event date is inside collector's lifespan, false if it is outside, null if collector
     * is not found or if there is an error.
     */
    @Deprecated
    public Boolean checkWithAuthorHarvard(LocalDate eventDate, String collector){
    	Boolean result = null;
        addToServiceName("Harvard List of Botanists");
        Model model = readHarvardBotanist(collector);
        if (model.isEmpty()) {
        	// no matches found.
            //insert space after a period and try again
            collector = collector.replaceAll("\\.", ". ").replaceAll("  ", " ");
            model = readHarvardBotanist(collector);
    	    if (model.isEmpty()) {
                addToComment("Unable to find collector " + collector + " in Harvard list of botanists.");
    		    return null;
    	    }
        }
        String[] dates = birthAndDeath(model);
        Integer birthYear = yearOf(dates[0]);
        Integer deathYear = yearOf(dates[1]);

        int year = eventDate.getYear();
        if ( (birthYear != null && (year < birthYear + 10)) ||          //assume before 10 years old is not valid
                (deathYear != null && (year > deathYear)) ) {
            setCurationStatus(CurationComment.UNABLE_CURATED);
            addToComment("Internal inconsistent: eventDate:" + eventDate + " doesn't lie within the life span of collector:" + collector);
            result =  false;
        } else if (birthYear == null || deathYear == null){
            addToComment("Unable to get the Life span data of collector:" + collector);
            result = null;
        }else{
            setCurationStatus(CurationComment.CORRECT);
            addToComment("life span check is OK");
            result = true;
        }
        return result;
    }

    private static Integer yearOf(String date) {
    	if (date==null) {
    		return null;
    	}
    	LocalDate extracted = DateUtils.extractDate(date);
    	return extracted==null ? null : extracted.getYear();
    }

    /**
     * Look up birth and death dates for a botanist in the Harvard list of botanists.
     * Uses now as the end of the interval if a birth date is given but no death date is
     * given.
     *
     * @param collector botanist to look up.
     * @return null or an interval from either birth to death or birth to the present.
     */
    public LocalDateInterval lookUpHarvardBotanist(String collector) {
    	LocalDateInterval result = null;
    	addToServiceName("Harvard List of Botanists");
    	Model model = readHarvardBotanist(collector);
    	if (model.isEmpty()) {
    		// no matches found.
            //insert space after a period
            String collector2 = collector.replaceAll("\\.", ". ").replaceAll("  ", " ").trim();
            if (!collector2.equals(collector)) {
               // try again
    	       model = readHarvardBotanist(collector2);
            }
    	    if (model.isEmpty()) {
                addToComment("Unable to find collector " + collector + " in Harvard list of botanists.");
    		    return null;
    	    }
    	}
    	String[] dates = birthAndDeath(model);
    	LocalDate startDate = dates[0]==null ? null : DateUtils.extractDate(dates[0]);
    	if (startDate!=null) {
    		LocalDate endDate = null;
    		if (dates[1]!=null) {
    			endDate = DateUtils.extractDate(dates[1]);
    		}
    		if (endDate==null) {
    			// If a birth date is given, but no death date, assume botanist is living.
    			endDate = LocalDate.now();
    		}
            addToComment("Found " + collector + "("+startDate +"-"+endDate+") in Harvard botanists list.");
    		try {
				result = new LocalDateInterval(startDate, endDate);
			} catch (EmptyDateException | DateOrderException e) {
				addToComment("Unable to use life span data of collector:" + collector + " " + e.getMessage());
			}
    	}  else  {
            addToComment("Unable to get life span data of collector:" + collector);
    	}

    	return result;
    }

    /**
     * Look up birth and death dates for an entomologist.  The FilteredPush list of entomologists
     * is no longer available, so this always returns null.
     *
     * @param collector entomologist to look up.
     * @return null.
     */
    public LocalDateInterval lookupEntomologist(String collector) {
    	return null;
    }

}
