/**  DateValidatorTest.java
 *
 * Copyright 2016 President and Fellows of Harvard College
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

import static org.junit.Assert.*;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.datakurator.ffdq.api.DQResponse;
import org.datakurator.ffdq.api.ResultValue;
import org.datakurator.ffdq.api.result.CompletenessValue;
import org.datakurator.ffdq.api.result.ComplianceValue;
import org.datakurator.ffdq.api.result.NumericalValue;
import org.datakurator.ffdq.model.ResultState;
import org.filteredpush.kuration.data.DateFragment;
import org.filteredpush.kuration.data.DateFragment.Stage;
import org.filteredpush.kuration.util.CurationComment;
import org.junit.Test;
import org.kurator.akka.data.CurationStep;

import java.util.Map;

/**
 * @author mole
 *
 */
public class DateValidatorTest {

	private static final Log logger = LogFactory.getLog(DateValidatorTest.class);
	
	/**
	 * Test method for {@link org.filteredpush.kuration.validators.DateValidator#validateEventConsistency(java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String, java.lang.String)}.
	 */
	@Test
	public void testValidateEventConsistency() {
		CurationStep testResult = DateValidator.validateEventConsistency("1904-02-05", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		logger.debug(testResult.getValidationMethodSpecification());
		assertEquals(CurationComment.CORRECT.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1906-02-05", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-03-05", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-08", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-05", "1904", "02", "05", "38", "38", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-05", "1904", "02", "05", "36", "38", null, "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-05T06:32Z", "1904", "02", "05", "36", "36", "08:00Z", "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-05T08:32Z", "1904", "02", "05", "36", "36", "08:32Z", "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.CORRECT.toString(), testResult.getCurationStates().get(0));
		
		testResult = DateValidator.validateEventConsistency("1904-02-05T08:32Z", "1904", "02", "05", "36", "36", "08:32:30Z", "Feb 5, 1904");
		logger.debug(testResult.getCurationComments().get(0));
		assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
		
		//TODO: Include verbatim in assessment when atomic parts are included.
		//testResult = DateValidator.validateEventConsistency("1904-02-05", "1904", "02", "05", "36", "36", null, "Feb 6, 1904");
		//logger.debug(testResult.getCurationComments().get(0));
		//assertEquals(CurationComment.UNABLE_CURATED.toString(), testResult.getCurationStates().get(0));
	}

	/**
	 * Test method for {@link org.filteredpush.kuration.validators.DateValidator#validateEventConsistencyWithContext(String, String, String, String, String, String, String, String, String)}.
	 */
	@Test
	public void testValidateEventConsistencyWithContext() {
		// empty eventDate, filled in from the atomic parts
		DateFragment testResult = DateValidator.validateEventConsistencyWithContext("01", "", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		Map<String, DQResponse<? extends ResultValue>> pre = testResult.getResults(Stage.PRE_ENHANCEMENT);
		assertEquals(CompletenessValue.NOT_COMPLETE.getLabel(), ((CompletenessValue) pre.get("eventDateIsNotEmpty").getValue()).getLabel());
		assertEquals(ResultState.INTERNAL_PREREQUISITES_NOT_MET.getLabel(), pre.get("eventDateIsConsistent").getResultState().getLabel());
		DQResponse<? extends ResultValue> fillIn = testResult.getResults(Stage.ENHANCEMENT).get("eventDateFromAtomicParts");
		assertEquals(ResultState.FILLED_IN.getLabel(), fillIn.getResultState().getLabel());
		assertEquals("1904-02-05", testResult.getEventDate());
		assertEquals("", testResult.getInitialValues().get("eventDate"));
		Map<String, DQResponse<? extends ResultValue>> post = testResult.getResults(Stage.POST_ENHANCEMENT);
		assertEquals(ComplianceValue.COMPLIANT.getLabel(), ((ComplianceValue) post.get("eventDateIsConsistent").getValue()).getLabel());
		assertEquals(ComplianceValue.COMPLIANT.getLabel(), ((ComplianceValue) post.get("checkVerbatimEventDate").getValue()).getLabel());
		assertEquals(ComplianceValue.COMPLIANT.getLabel(), ((ComplianceValue) post.get("eventDateSpecificToDay").getValue()).getLabel());
		assertEquals(86400L, ((Number) post.get("durationInSeconds").getValue().getObject()).longValue());

		// eventDate not consistent with the atomic parts, not amended
		testResult = DateValidator.validateEventConsistencyWithContext("02", "1906-02-05", "1904", "02", "05", "36", "36", null, "Feb 5, 1904");
		pre = testResult.getResults(Stage.PRE_ENHANCEMENT);
		assertEquals(ComplianceValue.NOT_COMPLIANT.getLabel(), ((ComplianceValue) pre.get("eventDateIsConsistent").getValue()).getLabel());
		assertTrue(testResult.getResults(Stage.ENHANCEMENT).isEmpty());
		assertTrue(testResult.getAmendedValues().isEmpty());

		// eventTime consistent with the time in eventDate
		testResult = DateValidator.validateEventConsistencyWithContext("03", "1904-02-05T08:32Z", "1904", "02", "05", "36", "36", "08:32Z", null);
		pre = testResult.getResults(Stage.PRE_ENHANCEMENT);
		assertEquals(ComplianceValue.COMPLIANT.getLabel(), ((ComplianceValue) pre.get("eventDateIsConsistentWithEventTime").getValue()).getLabel());
		assertEquals(CompletenessValue.COMPLETE.getLabel(), ((CompletenessValue) pre.get("eventDateContainsEventTime").getValue()).getLabel());
		assertEquals(ResultState.INTERNAL_PREREQUISITES_NOT_MET.getLabel(), pre.get("checkVerbatimEventDate").getResultState().getLabel());

		// nothing to construct an eventDate from
		testResult = DateValidator.validateEventConsistencyWithContext("04", null, null, null, null, null, null, null, null);
		fillIn = testResult.getResults(Stage.ENHANCEMENT).get("eventDateFromAtomicParts");
		assertEquals(ResultState.INTERNAL_PREREQUISITES_NOT_MET.getLabel(), fillIn.getResultState().getLabel());
		assertNull(testResult.getEventDate());
	}

	@Test
	public void testMeasureEventDateDurationInSeconds() {
		DQResponse<NumericalValue> result = DateValidator.measureEventDateDurationInSeconds("1904");
		assertEquals(ResultState.RUN_HAS_RESULT.getLabel(), result.getResultState().getLabel());
		assertEquals(ResultState.INTERNAL_PREREQUISITES_NOT_MET.getLabel(),
				DateValidator.measureEventDateDurationInSeconds("").getResultState().getLabel());
		assertEquals(ResultState.INTERNAL_PREREQUISITES_NOT_MET.getLabel(),
				DateValidator.measureEventDateDurationInSeconds("not a date").getResultState().getLabel());
	}
}
