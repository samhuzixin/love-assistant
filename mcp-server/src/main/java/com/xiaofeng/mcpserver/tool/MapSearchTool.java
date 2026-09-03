package com.xiaofeng.mcpserver.tool;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

@Service
public class MapSearchTool {

    private static final String BASE_URL = "https://restapi.amap.com/v3";

    private final String apiKey;

    public MapSearchTool(@Value("${amap.api-key}") String apiKey) {
        this.apiKey = apiKey;
    }

    @Tool(description = "Search POI (points of interest) by keywords and city using AMap")
    public String searchPOI(
            @ToolParam(description = "Search keywords, e.g. restaurant, hotel, school") String keywords,
            @ToolParam(description = "City name or code, e.g. beijing or leave empty for nationwide") String city) {
        try {
            String url = BASE_URL + "/place/text?key=" + apiKey
                    + "&keywords=" + URLEncoder.encode(keywords, StandardCharsets.UTF_8)
                    + "&offset=10" + (StrUtil.isNotBlank(city) ? "&city=" + URLEncoder.encode(city, StandardCharsets.UTF_8) : "");
            String response = HttpUtil.get(url);
            JSONObject json = JSONUtil.parseObj(response);
            if (!"1".equals(json.getStr("status"))) {
                return "AMap search failed: " + json.getStr("info");
            }
            var pois = json.getJSONArray("pois");
            if (pois == null || pois.isEmpty()) {
                return "No results found for: " + keywords;
            }
            return pois.stream().map(o -> (JSONObject) o).map(p ->
                    "- " + p.getStr("name") + " | " + p.getStr("address") + " | " + p.getStr("location") + " | " + p.getStr("type")
            ).collect(Collectors.joining("\n"));
        } catch (Exception e) {
            return "Search POI error: " + e.getMessage();
        }
    }

    @Tool(description = "Geocode: convert address to coordinates (longitude,latitude)")
    public String geocode(
            @ToolParam(description = "Address to geocode") String address) {
        try {
            String url = BASE_URL + "/geocode/geo?key=" + apiKey
                    + "&address=" + URLEncoder.encode(address, StandardCharsets.UTF_8);
            String response = HttpUtil.get(url);
            JSONObject json = JSONUtil.parseObj(response);
            if (!"1".equals(json.getStr("status"))) {
                return "Geocode failed: " + json.getStr("info");
            }
            var geocodes = json.getJSONArray("geocodes");
            if (geocodes == null || geocodes.isEmpty()) {
                return "No geocode results for: " + address;
            }
            return geocodes.stream().map(o -> (JSONObject) o).map(g ->
                    g.getStr("formatted_address") + " -> " + g.getStr("location")
            ).collect(Collectors.joining("\n"));
        } catch (Exception e) {
            return "Geocode error: " + e.getMessage();
        }
    }

    @Tool(description = "Reverse geocode: convert coordinates (longitude,latitude) to address")
    public String reverseGeocode(
            @ToolParam(description = "Longitude") String longitude,
            @ToolParam(description = "Latitude") String latitude) {
        try {
            String url = BASE_URL + "/geocode/regeo?key=" + apiKey
                    + "&location=" + longitude + "," + latitude;
            String response = HttpUtil.get(url);
            JSONObject json = JSONUtil.parseObj(response);
            if (!"1".equals(json.getStr("status"))) {
                return "Reverse geocode failed: " + json.getStr("info");
            }
            var regeocode = json.getJSONObject("regeocode");
            if (regeocode == null) {
                return "No reverse geocode result for: " + longitude + "," + latitude;
            }
            return regeocode.getStr("formatted_address") + "\n"
                    + regeocode.getJSONObject("addressComponent")
                        .getJSONArray("businessAreas").stream()
                        .map(o -> (JSONObject) o).map(b -> b.getStr("businessArea"))
                        .filter(StrUtil::isNotBlank)
                        .collect(Collectors.joining(", "));
        } catch (Exception e) {
            return "Reverse geocode error: " + e.getMessage();
        }
    }
}
