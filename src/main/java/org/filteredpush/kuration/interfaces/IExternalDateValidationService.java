package org.filteredpush.kuration.interfaces;

import java.time.LocalDate;

/**
 * Check a collecting event date against other collecting event records by the same collector.
 *
 * @see org.filteredpush.kuration.services.ExternalDateValidationService
 */
public interface IExternalDateValidationService extends ICurationWithFileService {
	 //internal
	public void validateDate(LocalDate eventDate, String collector, String latitude, String longitude);

   // public LocalDate getCorrectedDate();
}
