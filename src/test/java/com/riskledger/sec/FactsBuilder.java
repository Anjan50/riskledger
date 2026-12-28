package com.riskledger.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Builds a companyfacts document in the shape SEC serves. */
public class FactsBuilder {
    private final ObjectNode root = new ObjectMapper().createObjectNode();

    public FactsBuilder flow(String tag, String start, String end, long value, String form, String accn, String filed) {
        fact(tag, end, value, form, accn, filed).put("start", start);
        return this;
    }

    public FactsBuilder balance(String tag, String end, long value, String form, String accn, String filed) {
        fact(tag, end, value, form, accn, filed);
        return this;
    }

    /** A calendar-year 10-K for a company with ordinary figures, filed the following 15 February. */
    public FactsBuilder year(int year, long revenue, long netIncome, long debt) {
        String start = year + "-01-01";
        String end = year + "-12-31";
        String accn = "0001-" + year + "-FY";
        String filed = (year + 1) + "-02-15";
        return flow("Revenues", start, end, revenue, "10-K", accn, filed)
                .flow("NetIncomeLoss", start, end, netIncome, "10-K", accn, filed)
                .flow("OperatingIncomeLoss", start, end, netIncome * 2, "10-K", accn, filed)
                .flow("InterestExpense", start, end, 10, "10-K", accn, filed)
                .balance("LongTermDebtNoncurrent", end, debt, "10-K", accn, filed)
                .balance("LongTermDebtCurrent", end, 5, "10-K", accn, filed)
                .balance("StockholdersEquity", end, 500, "10-K", accn, filed)
                .balance("AssetsCurrent", end, 300, "10-K", accn, filed)
                .balance("LiabilitiesCurrent", end, 200, "10-K", accn, filed);
    }

    public JsonNode build() {
        return root;
    }

    private ObjectNode fact(String tag, String end, long value, String form, String accn, String filed) {
        return root.withObject("/facts/us-gaap/" + tag + "/units").withArray("USD").addObject()
                .put("end", end).put("val", value).put("form", form).put("accn", accn).put("filed", filed);
    }
}
