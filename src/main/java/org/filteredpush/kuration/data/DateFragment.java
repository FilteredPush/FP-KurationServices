/**  DateFragment.java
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
package org.filteredpush.kuration.data;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.datakurator.ffdq.api.DQResponse;
import org.datakurator.ffdq.api.ResultValue;

/**
 * The Event terms of one record, with the results of the date tests run on them
 * in each curation stage (pre-enhancement, enhancement, post-enhancement).
 *
 * Replaces the FFDQRecord subclass of kurator-ffdq 1.x: results are ffdq-api
 * {@link DQResponse} objects keyed by test name, in the order they were run.
 *
 * Created by lowery on 11/8/16.
 */
public class DateFragment {

	/** Curation stages, in the order they are run. */
	public enum Stage { PRE_ENHANCEMENT, ENHANCEMENT, POST_ENHANCEMENT }

	private final String recordId;
	private final Map<String, String> initialValues;
	private final Map<String, String> amendedValues = new HashMap<>();
	private final Map<Stage, Map<String, DQResponse<? extends ResultValue>>> results = new LinkedHashMap<>();

	public DateFragment(String recordId, String eventDate, String year, String month,
						String day, String startDayOfYear, String endDayOfYear,
						String eventTime, String verbatimEventDate) {
		this.recordId = recordId;
		Map<String, String> values = new HashMap<>();
		values.put("eventDate", eventDate);
		values.put("year", year);
		values.put("month", month);
		values.put("day", day);
		values.put("startDayOfYear", startDayOfYear);
		values.put("endDayOfYear", endDayOfYear);
		values.put("eventTime", eventTime);
		values.put("verbatimEventDate", verbatimEventDate);
		this.initialValues = Collections.unmodifiableMap(values);
		for (Stage stage : Stage.values()) {
			results.put(stage, new LinkedHashMap<>());
		}
	}

	/**
	 * @param term a term name without prefix, e.g. eventDate
	 * @return the current value of the term: the amended value if there is one, otherwise the initial value.
	 */
	public String get(String term) {
		if (amendedValues.containsKey(term)) {
			return amendedValues.get(term);
		}
		return initialValues.get(term);
	}

	/**
	 * Apply the proposed changes of an amendment to the current values.
	 * @param amendment the proposed values, keyed by term name, with or without the dwc: prefix
	 */
	public void applyAmendment(Map<String, String> amendment) {
		for (Map.Entry<String, String> entry : amendment.entrySet()) {
			String term = entry.getKey();
			if (term.startsWith("dwc:")) {
				term = term.substring(4);
			}
			amendedValues.put(term, entry.getValue());
		}
	}

	/**
	 * Record the result of a test.
	 * @param stage the curation stage the test ran in
	 * @param testName the name of the test
	 * @param response the test's result
	 */
	public void addResult(Stage stage, String testName, DQResponse<? extends ResultValue> response) {
		results.get(stage).put(testName, response);
	}

	/**
	 * @param stage a curation stage
	 * @return the results of the tests run in that stage, keyed by test name, in the order they were run.
	 */
	public Map<String, DQResponse<? extends ResultValue>> getResults(Stage stage) {
		return Collections.unmodifiableMap(results.get(stage));
	}

	public String getRecordId() {
		return recordId;
	}

	public Map<String, String> getInitialValues() {
		return initialValues;
	}

	public Map<String, String> getAmendedValues() {
		return Collections.unmodifiableMap(amendedValues);
	}

	public String getEventDate() {
		return get("eventDate");
	}

	public String getYear() {
		return get("year");
	}

	public String getMonth() {
		return get("month");
	}

	public String getDay() {
		return get("day");
	}

	public String getStartDayOfYear() {
		return get("startDayOfYear");
	}

	public String getEndDayOfYear() {
		return get("endDayOfYear");
	}

	public String getEventTime() {
		return get("eventTime");
	}

	public String getVerbatimEventDate() {
		return get("verbatimEventDate");
	}
}
