package org.filteredpush.kuration.services;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;

import org.filteredpush.kuration.interfaces.IExternalDateValidationService;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.kuration.util.CurationException;
import org.kurator.akka.data.CurationStep;

/**
 * Check a collecting event date for clustering with nearby (temporally and spatially)
 * collecting event dates by the same collector.  External as in comparison to other
 * collecting event records.
 *
 * <p><b>Not currently functional.</b>  The back end this service queried no longer exists,
 * so {@link #validateDate(LocalDate, String, String, String)} makes no assessment: it sets
 * the curation status to {@link CurationComment#UNABLE_DETERMINE_VALIDITY} and says why
 * in the comment.  The class is kept, with its interface, as a description of the service
 * and a place to rebuild it.</p>
 *
 * <h2>What the service provided (to version 1.x)</h2>
 *
 * <p>Given a collecting event date (dwc:eventDate), a collector (dwc:recordedBy) and a
 * location (dwc:decimalLatitude, dwc:decimalLongitude), it looked for other occurrence
 * records by the same collector, and flagged the record as a spatial outlier if the
 * collector would have had to travel implausibly fast to be at both places:</p>
 * <ol>
 *   <li>Find reference records with the same dwc:recordedBy, either in a MongoDB collection of
 *   occurrence records (host fp1.acis.ufl.edu, database db, collection Occurrence; query
 *   <code>{recordBy:"collector"}</code>) or in a Solr index of biologists' records
 *   (http://fp1.acis.ufl.edu:8983/solr/biologist; query <code>recordedBy:"collector"</code>,
 *   returning eventDate, decimalLatitude and decimalLongitude).  Both were hosted for the
 *   FilteredPush project at the University of Florida (ACIS) and are gone.</li>
 *   <li>Keep the reference records with an ISO 8601 eventDate within 7 days of the record's
 *   eventDate (temporal distance threshold).</li>
 *   <li>For each, compute the great circle distance between the two localities in km and
 *   divide by the number of days between the two dates.  If any gives 1000 km/day or more
 *   (travel distance threshold), the record is an outlier: UNABLE_CURATED, with the comment
 *   "This record is a spatial outlier since the location is far away from locations of
 *   reference records within 7 days of {eventDate}"; otherwise CORRECT.</li>
 * </ol>
 * <p>The 1.x implementation had defects that a rebuild should avoid: the result set was
 * never initialized (so any reference record caused a NullPointerException), coordinates
 * were parsed as long integers, two records on the same day divided by zero days, and the
 * cache file methods were unfinished (they read a flowering time file format).  Its service
 * name was given as "Harvard List of Botanists", which is the back end of
 * {@link InternalDateValidationService}, not of this service.</p>
 *
 * <h2>Rebuilding it</h2>
 *
 * <p>A replacement could take the reference records from an aggregator, e.g. the GBIF
 * occurrence search API (https://api.gbif.org/v1/occurrence/search?recordedBy=...&amp;eventDate=start,end
 * with has_coordinate=true), keeping the thresholds above and using
 * org.filteredpush.qc.georeference.util.GEOUtil (geo_ref_qc) for the distance.  Collector
 * names are not normalized across datasets, so matching on dwc:recordedBy (or, better,
 * dwc:recordedByID) needs care.  See also {@link CollectingEventOutlierIdentificationService},
 * which does a similar analysis within a set of records supplied by the caller.</p>
 *
 * @author Tianhong Song
 *
 */
public class ExternalDateValidationService extends BaseCurationService implements IExternalDateValidationService {

	private final String serviceName = "External date validation (not available)";

	public ExternalDateValidationService() {
		initDate(new CurationStep("ExternalDateValidaionService: Not initialized properly.", new HashMap<String, String>()));
	}

	protected void initDate(CurationStep curationStep) {
		initBase(curationStep);
	}

	/**
	 * Makes no assessment, as the back end of this service no longer exists; see the class documentation.
	 *
	 * @param eventDate the dwc:eventDate to check
	 * @param collector the dwc:recordedBy value
	 * @param latitude the dwc:decimalLatitude value
	 * @param longitude the dwc:decimalLongitude value
	 */
	@Override
	public void validateDate(LocalDate eventDate, String collector, String latitude, String longitude) {
		HashMap<String, String> initialValues = new HashMap<String, String>();
		initialValues.put("eventDate", eventDate == null ? null : eventDate.toString());
		initialValues.put("collector", collector);
		initialValues.put("latitude", latitude);
		initialValues.put("longitude", longitude);
		initDate(new CurationStep("Validate Collecting Event Date: compare with temporally and spatially nearby collecting events by the same collector. ", initialValues));
		setCurationStatus(CurationComment.UNABLE_DETERMINE_VALIDITY);
		addToComment("The external date validation service is not available: the collection of reference occurrence records it queried no longer exists.");
	}

	@Override
	public void setCacheFile(String file) throws CurationException {
		// no cache: the service makes no remote requests.
	}

	@Override
	public void flushCacheFile() throws CurationException {
	}

	@Override
	public List<List> getLog() {
		return null;
	}

	@Override
	public void setUseCache(boolean use) {
	}

	@Override
	public String getServiceName() {
		return serviceName;
	}

}
