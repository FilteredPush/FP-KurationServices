/**
 * 
 */
package org.filteredpush.kuration.util;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.filteredpush.qc.georeference.util.GEOUtil;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

/**
 * Representation of a single georeference assertion as made by GeoLocate's service.
 * 
 * @author mole
 *
 */
public class GeolocationResult implements Serializable {

	private static final long serialVersionUID = 5250497528282353757L;
	
	private static final Log logger = LogFactory.getLog(GeolocationResult.class);
	
	public static final int MIN_SCORE_THRESHOLD = 25;
	
	private Double latitude;
	private Double longitude;
	private Integer coordinateUncertainty;
	private Integer confidence;
	private String parseString;
	/**
	 * @param latitude to set
	 * @param longitude to set
	 * @param coordinateUncertainty to set
	 * @param confidence to set
	 * @param parseString to set
	 */
	public GeolocationResult(double latitude, double longitude, int coordinateUncertainty, int confidence,
			String parseString) {
		super();
		this.latitude = latitude;
		this.longitude = longitude;
		this.confidence = confidence;
		this.parseString = parseString;
		this.coordinateUncertainty = coordinateUncertainty;
	}
	
	/**
	 * Construct a list of georeferences from the GeoJSON response of the GeoLocate web service
	 * (glcwrap.aspx with fmt=geojson), keeping only results with a score above {@link #MIN_SCORE_THRESHOLD}.
	 * 
	 * @param geoJson the response of the GeoLocate service
	 * @return a list of the georeferences, empty if there are none
	 * @throws ParseException if the response is not JSON
	 */
	public static List<GeolocationResult> constructFromGeoJSON(String geoJson) throws ParseException { 
		ArrayList<GeolocationResult> resultList = new ArrayList<GeolocationResult>();
		if (geoJson==null || geoJson.trim().length()==0) { 
			return resultList;
		}
		Object parsed = new JSONParser().parse(geoJson);
		if (!(parsed instanceof JSONObject)) { 
			return resultList;
		}
		Object features = ((JSONObject)parsed).get("features");
		if (!(features instanceof JSONArray)) { 
			return resultList;
		}
		Iterator<?> i = ((JSONArray)features).iterator();
		while (i.hasNext()) { 
			JSONObject feature = (JSONObject) i.next();
			JSONObject geometry = (JSONObject) feature.get("geometry");
			JSONObject properties = (JSONObject) feature.get("properties");
			if (geometry==null || properties==null) { 
				continue;
			}
			JSONArray coordinates = (JSONArray) geometry.get("coordinates");
			int score = asInt(properties.get("score"));
			if (coordinates!=null && coordinates.size()>1 && score>MIN_SCORE_THRESHOLD) { 
				// GeoJSON coordinates are longitude, latitude
				double longitude = ((Number)coordinates.get(0)).doubleValue();
				double latitude = ((Number)coordinates.get(1)).doubleValue();
				int uncertainty = asInt(properties.get("uncertaintyRadiusMeters"));
				Object parsePattern = properties.get("parsePattern");
				resultList.add(new GeolocationResult(latitude, longitude, uncertainty, score, 
						parsePattern==null ? "" : parsePattern.toString()));
			}
		}
		return resultList;
	}

	/**
	 * @return the integer value of a number or of a string that holds one, otherwise 0
	 *   (GeoLocate reports some unknown values as "Unavailable").
	 */
	private static int asInt(Object value) { 
		if (value instanceof Number) { 
			return ((Number)value).intValue();
		}
		if (value!=null) { 
			try { 
				return Integer.parseInt(value.toString().trim());
			} catch (NumberFormatException e) { 
				logger.debug(e.getMessage());
			}
		}
		return 0;
	}

	public static boolean isLocationNearAResult(double latitude, double longitude, List<GeolocationResult> toCompare, int thresholdDistanceMeters) {
		boolean result = false;
		if (toCompare!=null && toCompare.size()>0) { 
			Iterator<GeolocationResult> i = toCompare.iterator();
			while (!result && i.hasNext()) { 
				GeolocationResult candidate = i.next();
				long distance = GEOUtil.calcDistanceHaversineMeters(latitude, longitude, candidate.getLatitude(), candidate.getLongitude());
				if (candidate.getCoordinateUncertaintyMeters()>0) { 
					if (distance<=candidate.getCoordinateUncertaintyMeters() || distance<=thresholdDistanceMeters) { 
						result = true;
					}
				} else { 
				    if (distance<=thresholdDistanceMeters) { 
				    	result = true;
				    }
				}
			}
		}
		return result;
	}
	
	
	public static GeoRefCacheValue getCachableNearAResult(double latitude, double longitude, List<GeolocationResult> toCompare, int thresholdDistanceMeters) {
		GeoRefCacheValue result = null;
		if (toCompare!=null && toCompare.size()>0) { 
			Iterator<GeolocationResult> i = toCompare.iterator();
			boolean matched = false;
			while (!matched && i.hasNext()) { 
				GeolocationResult candidate = i.next();
				long distance = GEOUtil.calcDistanceHaversineMeters(latitude, longitude, candidate.getLatitude(), candidate.getLongitude());
				if (candidate.getCoordinateUncertaintyMeters()>0) { 
					if (distance<=candidate.getCoordinateUncertaintyMeters()) { 
						matched = true;
						result = new GeoRefCacheValue(candidate.getLatitude(),candidate.getLongitude());
					}
				} else { 
				    if (distance<=thresholdDistanceMeters) { 
				    	matched = true;
						result = new GeoRefCacheValue(candidate.getLatitude(),candidate.getLongitude());
				    }
				}
			}
		}
		return result;
	}	
	
	/**
	 * @return the latitude
	 */
	public Double getLatitude() {
		return latitude;
	}
	/**
	 * @param latitude the latitude to set
	 */
	public void setLatitude(Double latitude) {
		this.latitude = latitude;
	}
	/**
	 * @return the longitude
	 */
	public Double getLongitude() {
		return longitude;
	}
	/**
	 * @param longitude the longitude to set
	 */
	public void setLongitude(Double longitude) {
		this.longitude = longitude;
	}
	/**
	 * @return the coordinateUncertainty
	 */
	public Integer getCoordinateUncertaintyMeters() {
		return coordinateUncertainty;
	}
	/**
	 * @param coordinateUncertainty the coordinateUncertainty to set
	 */
	public void setCoordinateUncertaintyMeters(Integer coordinateUncertainty) {
		this.coordinateUncertainty = coordinateUncertainty;
	}
	/**
	 * @return the confidence
	 */
	public Integer getConfidence() {
		return confidence;
	}
	/**
	 * @param confidence the confidence to set
	 */
	public void setConfidence(Integer confidence) {
		this.confidence = confidence;
	}
	/**
	 * @return the parseString
	 */
	public String getParseString() {
		return parseString;
	}
	/**
	 * @param parseString the parseString to set
	 */
	public void setParseString(String parseString) {
		this.parseString = parseString;
	}
	
	
}
