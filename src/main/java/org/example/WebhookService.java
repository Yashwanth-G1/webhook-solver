package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

@Service
public class WebhookService {

    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    // Configurable inputs (replace if needed)
    private final String generateWebhookUrl = "https://bfhldevapigw.healthrx.co.in/hiring/generateWebhook/JAVA";
    private final String name = "John Doe";
    private final String regNo = "REG12347"; // last two digits decide odd/even
    private final String email = "john@example.com";

    public void executeFlow() throws Exception {
        System.out.println("Starting startup flow: generate webhook...");

        // 1) POST to generateWebhook
        Map<String, String> body = new HashMap<>();
        body.put("name", name);
        body.put("regNo", regNo);
        body.put("email", email);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String,String>> request = new HttpEntity<>(body, headers);

        ResponseEntity<String> response = rest.postForEntity(generateWebhookUrl, request, String.class);

        if (response.getStatusCode() != HttpStatus.OK && response.getStatusCode() != HttpStatus.CREATED) {
            System.err.println("generateWebhook returned status: " + response.getStatusCode());
            System.err.println("Body: " + response.getBody());
            return;
        }

        // 2) Parse JSON response to extract webhook and accessToken
        JsonNode root = mapper.readTree(response.getBody());
        String webhook = root.path("webhook").asText(null);
        String accessToken = root.path("accessToken").asText(null);

        if (webhook == null || accessToken == null) {
            System.err.println("Missing webhook or accessToken in the response: " + response.getBody());
            return;
        }

        System.out.println("Received webhook: " + webhook);
        System.out.println("Received accessToken: (hidden)");

        // 3) Decide which question (example: regNo last two digits)
        int lastTwo = extractLastTwoDigits(regNo);
        boolean isEven = (lastTwo % 2) == 0;
        System.out.println("RegNo last two digits: " + lastTwo + " -> " + (isEven ? "Even (Question 2)" : "Odd (Question 1)"));

        // 4) Final SQL query (already filled)
        String finalSql = "WITH high_paid AS ( SELECT DISTINCT emp_id FROM payments WHERE amount > 70000 ), emps AS ( SELECT e.emp_id, e.first_name, e.last_name, e.department FROM employee e WHERE e.emp_id IN (SELECT emp_id FROM high_paid) ), emps_with_age AS ( SELECT d.department_id, d.department_name, e.emp_id, e.first_name, e.last_name, DATE_PART('year', AGE(CURRENT_DATE, e.dob))::int AS age FROM emps e JOIN department d ON e.department = d.department_id ), ranked AS ( SELECT department_id, department_name, emp_id, first_name, last_name, age, ROW_NUMBER() OVER (PARTITION BY department_id ORDER BY last_name, first_name) AS rn FROM emps_with_age ), agg AS ( SELECT department_id, department_name, ROUND(AVG(age)::numeric, 2) AS average_age, STRING_AGG(first_name || ' ' || last_name, ', ' ORDER BY rn) FILTER (WHERE rn <= 10) AS employee_list FROM ranked GROUP BY department_id, department_name ) SELECT d.department_name AS DEPARTMENT_NAME, a.average_age AS AVERAGE_AGE, COALESCE(a.employee_list, '') AS EMPLOYEE_LIST FROM department d LEFT JOIN agg a ON d.department_id = a.department_id ORDER BY d.department_id DESC;";

        // 5) Save SQL result to solution.txt
        storeResult(finalSql);

        // 6) Submit final SQL query to webhook
        HttpHeaders submitHeaders = new HttpHeaders();
        submitHeaders.setContentType(MediaType.APPLICATION_JSON);
        submitHeaders.set("Authorization", accessToken);

        Map<String, String> submitBody = new HashMap<>();
        submitBody.put("finalQuery", finalSql);

        HttpEntity<Map<String,String>> submitReq = new HttpEntity<>(submitBody, submitHeaders);
        ResponseEntity<String> submitResp = rest.postForEntity(webhook, submitReq, String.class);
        System.out.println("Submission status: " + submitResp.getStatusCode());
        System.out.println("Submission body: " + submitResp.getBody());
    }

    private int extractLastTwoDigits(String reg) {
        String digitsOnly = reg.replaceAll("\\D+", "");
        if (digitsOnly.length() == 0) return 0;
        if (digitsOnly.length() == 1) return Integer.parseInt(digitsOnly);
        String lastTwo = digitsOnly.substring(digitsOnly.length()-2);
        return Integer.parseInt(lastTwo);
    }

    private void storeResult(String finalSql) {
        try {
            File out = new File("solution.txt");
            try (FileWriter fw = new FileWriter(out, StandardCharsets.UTF_8, false)) {
                fw.write("regNo=" + regNo + System.lineSeparator());
                fw.write("finalQuery=" + System.lineSeparator());
                fw.write(finalSql + System.lineSeparator());
            }
            System.out.println("Stored final SQL to " + out.getAbsolutePath());
        } catch (Exception e) {
            System.err.println("Failed to store result: " + e.getMessage());
        }
    }
}
