/**  DateValidator.java
 *
 * Copyright 2016-2026 President and Fellows of Harvard College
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
package org.filteredpush.kuration.validators;

import java.util.HashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.datakurator.ffdq.annotations.ActedUpon;
import org.datakurator.ffdq.annotations.Amendment;
import org.datakurator.ffdq.annotations.Consulted;
import org.datakurator.ffdq.annotations.Dimension;
import org.datakurator.ffdq.annotations.Measure;
import org.datakurator.ffdq.annotations.Specification;
import org.datakurator.ffdq.annotations.Validation;
import org.datakurator.ffdq.api.DQResponse;
import org.datakurator.ffdq.api.result.AmendmentValue;
import org.datakurator.ffdq.api.result.CompletenessValue;
import org.datakurator.ffdq.api.result.ComplianceValue;
import org.datakurator.ffdq.api.result.NumericalValue;
import org.datakurator.ffdq.model.ResultState;
import org.filteredpush.kuration.data.DateFragment;
import org.filteredpush.kuration.data.DateFragment.Stage;
import org.filteredpush.kuration.util.CurationComment;
import org.filteredpush.qc.date.TimeExtractionException;
import org.filteredpush.qc.date.util.DateUtils;
import org.kurator.akka.data.CurationStep;


/**
 * Tests of the consistency of the Darwin Core Event terms of a record.
 *
 * The tests are static methods returning ffdq-api {@link DQResponse} objects, annotated
 * with the kurator-ffdq annotations. {@link #validateEventConsistencyWithContext} runs them
 * in pre-enhancement, enhancement and post-enhancement stages and returns the results
 * in a {@link DateFragment}.
 *
 * For the BDQ (TDWG Biodiversity Data Quality) Tests of the Event terms, see event_date_qc's DwCEventDQ.
 *
 * @author mole
 *
 */
public class DateValidator {

	private static final Log logger = LogFactory.getLog(DateValidator.class);

	private static final String EVENT_DATE_EMPTY = "dwc:eventDate does not contain a value.";

	/**
	 * Run the date tests on the Event terms of a record: the measures and validations,
	 * then, if dwc:eventDate is empty, an attempt to fill it in from the other terms,
	 * then the measures and validations again on the amended values.
	 *
	 * @param recordId an identifier for the record
	 * @param eventDate the dwc:eventDate value
	 * @param year the dwc:year value
	 * @param month the dwc:month value
	 * @param day the dwc:day value
	 * @param startDayOfYear the dwc:startDayOfYear value
	 * @param endDayOfYear the dwc:endDayOfYear value
	 * @param eventTime the dwc:eventTime value
	 * @param verbatimEventDate the dwc:verbatimEventDate value
	 * @return the record, with the results of each stage and any amended values.
	 */
	public static DateFragment validateEventConsistencyWithContext(String recordId, String eventDate, String year, String month,
																 String day, String startDayOfYear, String endDayOfYear,
																 String eventTime, String verbatimEventDate) {

		DateFragment record = new DateFragment(recordId, eventDate, year, month, day, startDayOfYear, endDayOfYear,
				eventTime, verbatimEventDate);

		runMeasuresAndValidations(record, Stage.PRE_ENHANCEMENT);

		if (DateUtils.isEmpty(record.getEventDate())) {
			DQResponse<AmendmentValue> fillIn = amendmentEventDateFromAtomicParts(record.getEventDate(),
					record.getVerbatimEventDate(), record.getStartDayOfYear(), record.getEndDayOfYear(),
					record.getYear(), record.getMonth(), record.getDay());
			record.addResult(Stage.ENHANCEMENT, "eventDateFromAtomicParts", fillIn);
			if (fillIn.getResultState().equals(ResultState.FILLED_IN)) {
				record.applyAmendment(fillIn.getValue().getObject());
			}
		}

		runMeasuresAndValidations(record, Stage.POST_ENHANCEMENT);

		return record;
	}

	private static void runMeasuresAndValidations(DateFragment record, Stage stage) {
		String eventDate = record.getEventDate();
		record.addResult(stage, "eventDateIsNotEmpty", measureEventDateCompleteness(eventDate));
		record.addResult(stage, "eventDateContainsEventTime", measureEventDateContainsTime(eventDate));
		record.addResult(stage, "durationInSeconds", measureEventDateDurationInSeconds(eventDate));

		record.addResult(stage, "eventDateIsConsistent", validationEventDateConsistentWithAtomicParts(eventDate,
				record.getStartDayOfYear(), record.getEndDayOfYear(), record.getYear(), record.getMonth(), record.getDay()));
		record.addResult(stage, "checkVerbatimEventDate", validationEventDateConsistentWithVerbatim(eventDate,
				record.getVerbatimEventDate()));
		record.addResult(stage, "eventDateIsConsistentWithEventTime", validationEventDateConsistentWithEventTime(eventDate,
				record.getEventTime()));
		record.addResult(stage, "eventDateSpecificToDay", validationEventDateSpecificToDay(eventDate));
		record.addResult(stage, "eventDateSpecificToMonthScale", validationEventDateSpecificToMonthScale(eventDate));
		record.addResult(stage, "eventDateSpecificToYearScale", validationEventDateSpecificToYearScale(eventDate));
		record.addResult(stage, "eventDateSpecificToDecadeScale", validationEventDateSpecificToDecadeScale(eventDate));
	}

	/*
	 * Measures
	 *
	 */

	@Measure(dimension = Dimension.COMPLETENESS, label = "EVENTDATE_COMPLETENESS", description = "Does dwc:eventDate contain a value?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET never; COMPLETE if dwc:eventDate is not empty, otherwise NOT_COMPLETE.")
	public static DQResponse<CompletenessValue> measureEventDateCompleteness(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<CompletenessValue> result = new DQResponse<>();
		result.setResultState(ResultState.RUN_HAS_RESULT);
		if (DateUtils.isEmpty(eventDate)) {
			result.setValue(CompletenessValue.NOT_COMPLETE);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			result.setValue(CompletenessValue.COMPLETE);
			result.addComment("dwc:eventDate does contain a value.");
		}
		return result;
	}

	@Measure(dimension = Dimension.COMPLETENESS, label = "EVENTDATE_CONTAINS_EVENTTIME", description = "Does dwc:eventDate contain a time?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLETE if dwc:eventDate contains a time, otherwise NOT_COMPLETE.")
	public static DQResponse<CompletenessValue> measureEventDateContainsTime(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<CompletenessValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			result.setResultState(ResultState.RUN_HAS_RESULT);
			if (DateUtils.containsTime(eventDate)) {
				result.setValue(CompletenessValue.COMPLETE);
				result.addComment("dwc:eventDate contains eventTime");
			} else {
				result.setValue(CompletenessValue.NOT_COMPLETE);
				result.addComment("dwc:eventDate does not contain eventTime");
			}
		}
		return result;
	}

	@Measure(dimension = Dimension.RESOLUTION, label = "EVENTDATE_DURATIONINSECONDS", description = "What is the duration of dwc:eventDate in seconds?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty or its duration cannot be determined; otherwise RUN_HAS_RESULT with the duration of dwc:eventDate in seconds.")
	public static DQResponse<NumericalValue> measureEventDateDurationInSeconds(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<NumericalValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			try {
				long duration = DateUtils.measureDurationSeconds(eventDate);
				result.setResultState(ResultState.RUN_HAS_RESULT);
				result.setValue(new NumericalValue(duration));
				if (duration > 0) {
					result.addComment("Number of seconds in this dwc:eventDate");
				} else {
					result.addComment("dwc:eventDate does not contain an interval of time");
				}
			} catch (TimeExtractionException e) {
				result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
				result.addComment("Unable to determine the duration of dwc:eventDate: " + e.getMessage());
			}
		}
		return result;
	}

	/*
	 * Validations
	 *
	 */

	@Validation(label = "EVENTDATE_SPECIFIC_TO_DECADE", description = "Does dwc:eventDate specify a duration of a decade or less?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLIANT if dwc:eventDate specifies a duration of a decade or less, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateSpecificToDecadeScale(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			compliance(result, DateUtils.specificToDecadeScale(eventDate),
					"dwc:eventDate specifies a duration of a decade or less.",
					"dwc:eventDate does not specify a duration of a decade or less.");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_SPECIFIC_TO_YEAR", description = "Does dwc:eventDate specify a duration of a year or less?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLIANT if dwc:eventDate specifies a duration of a year or less, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateSpecificToYearScale(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			compliance(result, DateUtils.specificToYearScale(eventDate),
					"dwc:eventDate specifies a duration of a year or less.",
					"dwc:eventDate does not specify a duration of a year or less.");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_SPECIFIC_TO_MONTH", description = "Does dwc:eventDate specify a duration of a month or less?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLIANT if dwc:eventDate specifies a duration of a month or less, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateSpecificToMonthScale(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			compliance(result, DateUtils.specificToMonthScale(eventDate),
					"dwc:eventDate specifies a duration of a month or less.",
					"dwc:eventDate does not specify a duration of a month or less.");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_SPECIFIC_TO_DAY", description = "Does dwc:eventDate specify a duration of a day or less?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLIANT if dwc:eventDate specifies a duration of a day or less, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateSpecificToDay(@ActedUpon("dwc:eventDate") String eventDate) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			compliance(result, DateUtils.specificToDay(eventDate),
					"dwc:eventDate specifies a duration of a day or less.",
					"dwc:eventDate does not specify a duration of a day or less.");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_CONSISTENT_WITH_EVENTTIME", description = "Is the time in dwc:eventDate consistent with dwc:eventTime?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate or dwc:eventTime is empty; COMPLIANT if the time in dwc:eventDate is the same as dwc:eventTime, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateConsistentWithEventTime(
			@ActedUpon("dwc:eventDate") String eventDate,
			@Consulted("dwc:eventTime") String eventTime) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else if (DateUtils.isEmpty(eventTime)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment("dwc:eventTime does not contain a value.");
		} else {
			String dateTime = DateUtils.extractZuluTime(eventDate);
			boolean isConsistent = dateTime != null && dateTime.equals(DateUtils.extractZuluTime("1970-01-10T" + eventTime));
			compliance(result, isConsistent,
					"dwc:eventDate is consistent with eventTime ([" + eventTime + "]<>[" + eventDate + "])",
					"dwc:eventDate is not consistent with eventTime");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_CONSISTENT_WITH_VERBATIMEVENTDATE", description = "Does dwc:verbatimEventDate parse to the same value as dwc:eventDate?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate or dwc:verbatimEventDate is empty; COMPLIANT if dwc:verbatimEventDate parses to the value of dwc:eventDate, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateConsistentWithVerbatim(
			@ActedUpon("dwc:eventDate") String eventDate,
			@Consulted("dwc:verbatimEventDate") String verbatimEventDate) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else if (DateUtils.isEmpty(verbatimEventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment("dwc:verbatimEventDate does not contain a value.");
		} else {
			String extractedVerbatimDate = DateUtils.createEventDateFromParts(verbatimEventDate, null, null, null, null, null);
			compliance(result, extractedVerbatimDate != null && eventDate.trim().equals(extractedVerbatimDate.trim()),
					"dwc:verbatimEventDate parses to the same value as dwc:eventDate.",
					"dwc:verbatimEventDate does not parse to the same value as dwc:eventDate " +
							"([" + extractedVerbatimDate + "]<>[" + eventDate + "]). ");
		}
		return result;
	}

	@Validation(label = "EVENTDATE_CONSISTENT_WITH_ATOMIC_PARTS", description = "Is dwc:eventDate consistent with dwc:year, dwc:month, dwc:day, dwc:startDayOfYear and dwc:endDayOfYear?")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is empty; COMPLIANT if dwc:eventDate is consistent with the atomic parts, otherwise NOT_COMPLIANT.")
	public static DQResponse<ComplianceValue> validationEventDateConsistentWithAtomicParts(
			@ActedUpon("dwc:eventDate") String eventDate,
			@Consulted("dwc:startDayOfYear") String startDayOfYear,
			@Consulted("dwc:endDayOfYear") String endDayOfYear,
			@Consulted("dwc:year") String year,
			@Consulted("dwc:month") String month,
			@Consulted("dwc:day") String day) {
		DQResponse<ComplianceValue> result = new DQResponse<>();
		if (DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment(EVENT_DATE_EMPTY);
		} else {
			compliance(result, DateUtils.isConsistent(eventDate, startDayOfYear, endDayOfYear, year, month, day),
					"dwc:eventDate is consistent with atomic parts",
					"dwc:eventDate is not consistent with atomic parts (" + eventDate + " <> [" + startDayOfYear + "]["
							+ endDayOfYear + "][" + year + "][" + month + "][" + day + "])");
		}
		return result;
	}

	/*
	 * Amendments
	 *
	 */

	@Amendment(label = "EVENTDATE_FROM_ATOMIC_PARTS", description = "Fill in an empty dwc:eventDate from dwc:verbatimEventDate and the atomic parts.")
	@Specification("INTERNAL_PREREQUISITES_NOT_MET if dwc:eventDate is not empty, or if dwc:year and dwc:verbatimEventDate are both empty; "
			+ "FILLED_IN dwc:eventDate if a date or date range can be constructed from dwc:verbatimEventDate, dwc:startDayOfYear, dwc:endDayOfYear, "
			+ "dwc:year, dwc:month and dwc:day; otherwise NOT_AMENDED.")
	public static DQResponse<AmendmentValue> amendmentEventDateFromAtomicParts(
			@ActedUpon("dwc:eventDate") String eventDate,
			@Consulted("dwc:verbatimEventDate") String verbatimEventDate,
			@Consulted("dwc:startDayOfYear") String startDayOfYear,
			@Consulted("dwc:endDayOfYear") String endDayOfYear,
			@Consulted("dwc:year") String year,
			@Consulted("dwc:month") String month,
			@Consulted("dwc:day") String day) {
		DQResponse<AmendmentValue> result = new DQResponse<>();
		if (!DateUtils.isEmpty(eventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment("dwc:eventDate contains a value.");
		} else if (DateUtils.isEmpty(year) && DateUtils.isEmpty(verbatimEventDate)) {
			result.setResultState(ResultState.INTERNAL_PREREQUISITES_NOT_MET);
			result.addComment("dwc:year and dwc:verbatimEventDate do not contain values.");
			result.addComment("Event does not specify an identifiable date or date range.");
		} else {
			String newEventDate = DateUtils.createEventDateFromParts(verbatimEventDate, startDayOfYear, endDayOfYear,
					year, month, day);
			if (newEventDate != null) {
				result.setResultState(ResultState.FILLED_IN);
				Map<String, String> values = new HashMap<>();
				values.put("dwc:eventDate", newEventDate);
				result.setValue(new AmendmentValue(values));
				result.addComment("Constructed event date from atomic parts.");
			} else {
				result.setResultState(ResultState.NOT_AMENDED);
				result.addComment("Unable to construct an event date from atomic parts.");
			}
		}
		return result;
	}

	private static void compliance(DQResponse<ComplianceValue> result, boolean compliant, String compliantComment,
			String notCompliantComment) {
		result.setResultState(ResultState.RUN_HAS_RESULT);
		if (compliant) {
			result.setValue(ComplianceValue.COMPLIANT);
			result.addComment(compliantComment);
		} else {
			result.setValue(ComplianceValue.NOT_COMPLIANT);
			result.addComment(notCompliantComment);
		}
	}

	/**
	 * validate the consistency of the values in the Event terms for a record.
     *
	 * @param eventDate the dwc:eventDate value
	 * @param year the dwc:year value
	 * @param month the dwc:month value
	 * @param day the dwc:day value
	 * @param startDayOfYear the dwc:startDayOfYear value
	 * @param endDayOfYear the dwc:endDayOfYear value
	 * @param eventTime the dwc:eventTime value
	 * @param verbatimEventDate the dwc:verbatimEventDate value
	 * @return a CurationStep value reporting on the consistency of the provided terms.
	 */
	public static CurationStep validateEventConsistency(String eventDate, String year, String month, String day, String startDayOfYear, String endDayOfYear, String eventTime, String verbatimEventDate) { 
		Map<String,String> initialValues = new HashMap<String,String>();
		Map<String,String> curatedValues = new HashMap<String,String>();
		initialValues.put("eventDate", eventDate);
		initialValues.put("year", year);
		initialValues.put("month", month);
		initialValues.put("day", day);
		initialValues.put("startDayOfYear", startDayOfYear);
		initialValues.put("endDayOfYear", endDayOfYear);
		initialValues.put("eventTime", eventTime);
		initialValues.put("verbatimEventDate", verbatimEventDate);
		String specification = "";
		CurationStep result = new CurationStep(specification, initialValues);
		
		String scopeTestValue = null;
		

        // example alternative organization splitting more clearly into individual tests
		if (DateUtils.isEmpty(eventDate)) {
			result.addCurationComment("dwc:eventDate does not contain a value.");
		} else {
            result.addCurationComment("dwc:eventDate does contain a value.");
		}

		if (DateUtils.isEmpty(year) && DateUtils.isEmpty(verbatimEventDate) ) {
				result.addCurationComment("dwc:year and dwc:verbatimEventDate do not contain values.");
		}
		if (DateUtils.isEmpty(eventDate) && DateUtils.isEmpty(year) && DateUtils.isEmpty(verbatimEventDate) ) {
				result.addCurationComment("Event does not specify an identifiable date or date range.");
				result.addCurationState(CurationComment.UNABLE_DETERMINE_VALIDITY);
		}

		if (DateUtils.isEmpty(eventDate)) {
			result.addCurationComment("dwc:eventDate does not contain a value.");
			if (DateUtils.isEmpty(year) && DateUtils.isEmpty(verbatimEventDate) ) { 
				result.addCurationComment("dwc:year and dwc:verbatimEventDate do not contain values.");
				result.addCurationComment("Event does not specify an identifiable date or date range.");
				result.addCurationState(CurationComment.UNABLE_DETERMINE_VALIDITY);
			} else { 
				String newEventDate = DateUtils.createEventDateFromParts(verbatimEventDate, startDayOfYear, endDayOfYear, year, month, day);
				if (newEventDate!=null) { 
					result.addCurationState(CurationComment.FILLED_IN);
					curatedValues.put("eventDate", newEventDate);
					scopeTestValue = newEventDate;
				} else { 
					result.addCurationComment("Unable to construct an event date from atomic parts.");
					result.addCurationState(CurationComment.UNABLE_CURATED);
				}
			}
		} else { 
			if (DateUtils.isConsistent(eventDate, startDayOfYear, endDayOfYear, year, month, day)) { 
				result.addCurationComment("dwc:eventDate is consistent with atomic parts");
				result.addCurationState(CurationComment.CORRECT);
				scopeTestValue = eventDate;
			} else {
				result.addCurationComment("dwc:eventDate is not consistent with atomic parts (" + eventDate + " <> [" + startDayOfYear + "][" + endDayOfYear + "][" + year + "][" + month + "][" + day + "])");
				result.addCurationState(CurationComment.UNABLE_CURATED);
			}
		}
		
		if (!DateUtils.isEmpty(verbatimEventDate)) { 
			String extractedVerbatimDate = DateUtils.createEventDateFromParts(verbatimEventDate, null, null, null, null, null);
			if (!DateUtils.isEmpty(eventDate)) {
				if (extractedVerbatimDate != null) {
					if (eventDate.trim().equals(extractedVerbatimDate.trim())) {
						result.addCurationComment("dwc:verbatimEventDate parses to the same value as dwc:eventDate.");
					} else {
						result.addCurationComment("dwc:verbatimEventDate does not parse to the same value as dwc:eventDate ([" + extractedVerbatimDate + "]<>[" + eventDate + "]). ");
					}
				} else {
					result.addCurationComment("Unable to parse dwc:verbatimEventDate");
					result.replaceCurationStates(CurationComment.UNABLE_DETERMINE_VALIDITY);
				}
			} else {
				result.addCurationComment("dwc:verbatimEventDate has a value while dwc:eventDate does not (["+ extractedVerbatimDate + "]). ");
			}
		}
		
		if (!DateUtils.isEmpty(eventTime)) {
			if (DateUtils.containsTime(eventDate)) { 
				if (!DateUtils.extractZuluTime(eventDate).equals(DateUtils.extractZuluTime("1970-01-10T" + eventTime))) { 
					result.addCurationComment("dwc:eventDate is not consistent with eventTime");
					result.replaceCurationStates(CurationComment.UNABLE_CURATED);
			    } else { 
				    logger.debug(DateUtils.extractZuluTime(eventDate).equals(DateUtils.extractZuluTime("1970-01-10T" + eventTime)));
			    }
			}
		}
		
		if (scopeTestValue!=null) { 
			if (DateUtils.specificToDay(scopeTestValue)) { 
				result.addCurationComment("dwc:eventDate specifies a date to a day or less.");
			} else { 
				if (DateUtils.specificToMonthScale(scopeTestValue)) { 
				    result.addCurationComment("dwc:eventDate specifies a date range of between a day and a month.");
				} else { 
					if (DateUtils.specificToYearScale(scopeTestValue)) { 
						result.addCurationComment("dwc:eventDate specifies a date range of between a month and a year.");
					} else { 
						if (DateUtils.specificToDecadeScale(scopeTestValue)) { 
						    result.addCurationComment("dwc:eventDate specifies a date range of between a year and a decade.");
						} else { 
						    result.addCurationComment("dwc:eventDate specifies a date range spanning more than a decade.");
						}
					}
				}   
			}
		}
		
		
		return result;
	}
	
}
