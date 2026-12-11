/*******************************************************************************
 * Copyright (C) 2005, 2026 Wolfgang Schramm and Contributors
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110, USA
 *******************************************************************************/
package net.tourbook.importdata;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.tourbook.application.TourbookPlugin;
import net.tourbook.common.time.TimeTools;
import net.tourbook.database.TourDatabase;
import net.tourbook.preferences.ITourbookPreferences;
import net.tourbook.preferences.PrefPageViews;

import io.modelcontextprotocol.json.McpJsonMapper;

/**
 * MCP tool "get_tour_weather": Returns the minimum and maximum temperature of all tours and the
 * overall extremes.
 * <p>
 * The temperature source (measured from the device or from a weather provider/manually entered)
 * is selected with the same preference as the "combined" temperature columns in the tour book
 * view. When the preferred source has no value, the other source is used. A value of 0 means "no
 * value", the same as in the tour book view.
 */
public class MCPTool_TourWeather {

   public static final String             TOOL_NAME           = "get_tour_weather";                                                                      //$NON-NLS-1$
   public static final String             TOOL_DESCRIPTION    =
         "Get the minimum and maximum temperature (in \u00B0C) of all tours in the MyTourbook database,"                                                 //$NON-NLS-1$
               + " and the lowest and highest temperature over all tours. Tours without temperature values are omitted.";                                //$NON-NLS-1$
   public static final String             TOOL_INPUT_SCHEMA   = "{\"type\":\"object\",\"properties\":{}}";                                               //$NON-NLS-1$

   private static final String            SOURCE_DEVICE       = "device";                                                                                //$NON-NLS-1$
   private static final String            SOURCE_WEATHER      = "weather";                                                                               //$NON-NLS-1$

   private static final String            SQL_ALL_TOURS       = "SELECT"                                                                                 //                                                                 //$NON-NLS-1$
         + " tourId,"                                                                                                                                    //                                    1                                                                   //$NON-NLS-1$
         + " tourStartTime,"                                                                                                                             //                             2                                                                   //$NON-NLS-1$
         + " timeZoneId,"                                                                                                                                //                                3                                                                   //$NON-NLS-1$
         + " tourTitle,"                                                                                                                                 //                                 4                                                                   //$NON-NLS-1$
         + " weather_Temperature_Min,"                                                                                                                   //                   5                                                                   //$NON-NLS-1$
         + " weather_Temperature_Max,"                                                                                                                   //                   6                                                                   //$NON-NLS-1$
         + " weather_Temperature_Min_Device,"                                                                                                            //            7                                                                   //$NON-NLS-1$
         + " weather_Temperature_Max_Device"                                                                                                             //             8                                                                   //$NON-NLS-1$
         + " FROM " + TourDatabase.TABLE_TOUR_DATA                                                                                                       //                                                                           //$NON-NLS-1$
         + " ORDER BY tourStartTime";                                                                                                                    //                                                                                        //$NON-NLS-1$

   private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

   private MCPTool_TourWeather() {}

   /**
    * @param jsonMapper
    *
    * @return JSON with the min/max temperatures of all tours
    *
    * @throws SQLException
    * @throws IOException
    */
   public static String getTourWeather(final McpJsonMapper jsonMapper) throws SQLException, IOException {

      final boolean isDevicePreferred = PrefPageViews.VIEW_TEMPERATURE_VALUES_FROM_DEVICE.equals(
            TourbookPlugin.getPrefStore().getString(ITourbookPreferences.VIEW_PREFERRED_TEMPERATURE_VALUE));

      final List<Map<String, Object>> allTours = new ArrayList<>();

      Map<String, Object> tourWithMinTemperature = null;
      Map<String, Object> tourWithMaxTemperature = null;
      float overallMin = Float.MAX_VALUE;
      float overallMax = -Float.MAX_VALUE;

      try (Connection conn = TourDatabase.getInstance().getConnection();
            PreparedStatement statement = conn.prepareStatement(SQL_ALL_TOURS);
            ResultSet result = statement.executeQuery()) {

         while (result.next()) {

            final float weatherMin = result.getFloat(5);
            final float weatherMax = result.getFloat(6);
            final float deviceMin = result.getFloat(7);
            final float deviceMax = result.getFloat(8);

            final boolean isDeviceAvailable = deviceMin != 0 || deviceMax != 0;
            final boolean isWeatherAvailable = weatherMin != 0 || weatherMax != 0;

            final boolean isUseDevice = isDevicePreferred
                  ? isDeviceAvailable
                  : isDeviceAvailable && isWeatherAvailable == false;

            if (isUseDevice == false && isWeatherAvailable == false) {

               // there are no temperature values for this tour
               continue;
            }

            final float tourMin = isUseDevice ? deviceMin : weatherMin;
            final float tourMax = isUseDevice ? deviceMax : weatherMax;

            final Map<String, Object> tour = new LinkedHashMap<>();
            tour.put("tourId", result.getLong(1)); //$NON-NLS-1$
            tour.put("startTime", formatStartTime(result.getLong(2), result.getString(3))); //$NON-NLS-1$
            tour.put("title", result.getString(4)); //$NON-NLS-1$
            tour.put("minTemperature", round(tourMin)); //$NON-NLS-1$
            tour.put("maxTemperature", round(tourMax)); //$NON-NLS-1$
            tour.put("source", isUseDevice ? SOURCE_DEVICE : SOURCE_WEATHER); //$NON-NLS-1$

            allTours.add(tour);

            if (tourMin < overallMin) {
               overallMin = tourMin;
               tourWithMinTemperature = tour;
            }

            if (tourMax > overallMax) {
               overallMax = tourMax;
               tourWithMaxTemperature = tour;
            }
         }
      }

      final Map<String, Object> response = new LinkedHashMap<>();
      response.put("unit", "\u00B0C"); //$NON-NLS-1$ //$NON-NLS-2$
      response.put("numberOfToursWithTemperature", allTours.size()); //$NON-NLS-1$
      response.put("lowestTemperature", tourWithMinTemperature == null ? null : createExtreme(tourWithMinTemperature, "minTemperature")); //$NON-NLS-1$ //$NON-NLS-2$
      response.put("highestTemperature", tourWithMaxTemperature == null ? null : createExtreme(tourWithMaxTemperature, "maxTemperature")); //$NON-NLS-1$ //$NON-NLS-2$
      response.put("tours", allTours); //$NON-NLS-1$

      return jsonMapper.writeValueAsString(response);
   }

   private static Map<String, Object> createExtreme(final Map<String, Object> tour, final String temperatureKey) {

      final Map<String, Object> extreme = new LinkedHashMap<>();

      extreme.put("temperature", tour.get(temperatureKey)); //$NON-NLS-1$
      extreme.put("tourId", tour.get("tourId")); //$NON-NLS-1$ //$NON-NLS-2$
      extreme.put("startTime", tour.get("startTime")); //$NON-NLS-1$ //$NON-NLS-2$
      extreme.put("title", tour.get("title")); //$NON-NLS-1$ //$NON-NLS-2$

      return extreme;
   }

   private static String formatStartTime(final long tourStartTime, final String timeZoneId) {

      ZoneId zoneId = TimeTools.getDefaultTimeZone();

      if (timeZoneId != null) {
         try {
            zoneId = ZoneId.of(timeZoneId);
         } catch (final Exception e) {
            // use default time zone
         }
      }

      return ZonedDateTime.ofInstant(Instant.ofEpochMilli(tourStartTime), zoneId).format(DATE_TIME_FORMATTER);
   }

   /**
    * Round to 1 decimal place
    */
   private static double round(final float value) {

      return Math.round(value * 10) / 10.0;
   }
}
