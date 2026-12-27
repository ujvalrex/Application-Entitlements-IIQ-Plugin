package dev.rex.ApplicationEntitlementsPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import javax.ws.rs.Consumes;
import javax.ws.rs.DefaultValue;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import sailpoint.api.SailPointContext;
import sailpoint.authorization.UnauthorizedAccessException;
import sailpoint.object.Application;
import sailpoint.object.Filter;
import sailpoint.object.ManagedAttribute;
import sailpoint.object.QueryOptions;
import sailpoint.rest.plugin.BasePluginResource;
import sailpoint.rest.plugin.RequiredRight;
import sailpoint.tools.GeneralException;
import sailpoint.tools.Util;

@Path("ApplicationEntitlementsPlugin")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ApplicationEntitlementsPluginRESTCall extends BasePluginResource {

    // Paging limits enforced on the server, whatever the browser sends...
    private static final int DEFAULT_PAGE_SIZE = 25;
    private static final int MAX_PAGE_SIZE = 100;

    @Override
    public String getPluginName() {
        return "ApplicationEntitlementsPlugin";
    }

    // Builds an HTTP 400 response with a small JSON body, for invalid input...
    private WebApplicationException badRequest(String message) {
        return new WebApplicationException(
            Response.status(Response.Status.BAD_REQUEST)
                    .entity(Collections.singletonMap("error", message))
                    .type(MediaType.APPLICATION_JSON)
                    .build());
    }

    private void assertApplicationInScope(String applicationId) throws GeneralException {
        if (!Util.isNotNullOrEmpty(applicationId)) {
            throw badRequest("applicationId is required");
        }
        QueryOptions qo = new QueryOptions();
        qo.addFilter(Filter.eq("id", applicationId));
        qo.setScopeResults(true);   // applies the caller's controlled scopes
        if (getContext().countObjects(Application.class, qo) == 0) {
            // same answer for "doesn't exist" and "out of scope" so ids can't be probed
            throw new UnauthorizedAccessException("Not authorized for this application");
        }
    }
    
    @GET
    @Path("applicationName")
    @Produces(MediaType.APPLICATION_JSON)
    @RequiredRight("ManageApplication")
    public Map<String, String> getApplicationName(@QueryParam("applicationId") String applicationId) throws Exception {
        assertApplicationInScope(applicationId);
        Map<String, String> responseMap = new HashMap<>();
        if (Util.isNotNullOrEmpty(applicationId)) {
            SailPointContext context = getContext();
            Application appObj = context.getObject(Application.class, applicationId);
            if (appObj != null) {
                responseMap.put("applicationName", appObj.getName());
            }
        }
        return responseMap;
    }

    @GET
    @Path("entitlementAttributeTypes")
    @Produces(MediaType.APPLICATION_JSON)
    @RequiredRight("ManageApplication")
    public Map<String, Object> getEntitlementAttributeTypes(@QueryParam("applicationId") String applicationId) throws Exception {
        assertApplicationInScope(applicationId);
        Map<String, Object> responseMap = new HashMap<String, Object>();
        if (Util.isNotNullOrEmpty(applicationId)) {
            SailPointContext context = getContext();
            List<String> entitlementAttributeTypes = null;
            
            Application appObj = context.getObject(Application.class, applicationId);
            if (appObj != null) {
                //Get the Entitlement Attribute Types for the given Application ID...
                if (appObj.getEntitlementAttributeNames() != null && !appObj.getEntitlementAttributeNames().isEmpty()) {
                    entitlementAttributeTypes = new ArrayList<>(appObj.getEntitlementAttributeNames());
                    
                    Collections.sort(entitlementAttributeTypes);

                    responseMap.put("attributeTypes", entitlementAttributeTypes);
                }
            }
        }
        return responseMap;
    }

    @GET
    @Path("entitlements")
    @Produces(MediaType.APPLICATION_JSON)
    @RequiredRight("ManageApplication")
    public Map<String, Object> getApplicationEntitlements(
                                @QueryParam("applicationId") String applicationId, 
                                @QueryParam("start") @DefaultValue("0") int start, 
                                @QueryParam("limit") @DefaultValue("25") int limit,
                                @QueryParam("q") String searchTerm,
                                @QueryParam("attributeType") String entitlementAttributeType) throws Exception {
        assertApplicationInScope(applicationId);

        //Reject a negative start and cap the page size, before any query is built...
        if (start < 0) {
            throw badRequest("start must be 0 or greater");
        }
        if (limit < 1) {
            limit = DEFAULT_PAGE_SIZE;
        }
        if (limit > MAX_PAGE_SIZE) {
            limit = MAX_PAGE_SIZE;
        }

        Map<String, Object> finalResponseMap = new HashMap<String, Object>();
        if (Util.isNotNullOrEmpty(applicationId)) {
            SailPointContext context = getContext();

            //The Filter used for Search Query provided by the user in the search box...
            Filter searchFilter = null;
            if (Util.isNotNullOrEmpty(searchTerm)) {
                // JAX-RS has already URL-decoded the query parameter, so it is used as received...
                searchTerm = searchTerm.trim();
                searchFilter = Filter.or(
                    Filter.like("value", searchTerm, Filter.MatchMode.ANYWHERE),
                    Filter.like("displayName", searchTerm, Filter.MatchMode.ANYWHERE)
                );
            }

            QueryOptions applicationEntQueryOptions_PaginationFilter = new QueryOptions();
            applicationEntQueryOptions_PaginationFilter.addFilter(Filter.eq("application.id", applicationId));
            if (searchFilter != null) {
                applicationEntQueryOptions_PaginationFilter.addFilter(searchFilter);
            }

            // Add the entitlement attribute type filter if provided...
            if (Util.isNotNullOrEmpty(entitlementAttributeType)) {
                applicationEntQueryOptions_PaginationFilter.addFilter(Filter.eq("attribute", entitlementAttributeType));
            }
            applicationEntQueryOptions_PaginationFilter.setDistinct(true);

            //Get the Actual Total Count of Managed Attributes based on the provided filters (counted once, before paging is applied)....
            int totalCount = context.countObjects(ManagedAttribute.class, applicationEntQueryOptions_PaginationFilter);

            if (totalCount > 0) {
                applicationEntQueryOptions_PaginationFilter.setFirstRow(start);
                applicationEntQueryOptions_PaginationFilter.setResultLimit(limit);

                Iterator<ManagedAttribute> applicationEntIterator = context.search(ManagedAttribute.class, applicationEntQueryOptions_PaginationFilter);
                Map<String, Map<String, String>> entitlementsMap = new HashMap<String, Map<String, String>>();
                while (applicationEntIterator.hasNext()) {
                    Map<String, String> eachEntitlementDetails = new HashMap<String, String>();

                    ManagedAttribute managedAttribute = applicationEntIterator.next();
                    String managedAttributeID = managedAttribute.getId();

                    //Get the values of each entitlement...
                    eachEntitlementDetails.put("managedAttributeID", managedAttribute.getId());
                    eachEntitlementDetails.put("attributeName", managedAttribute.getAttribute());
                    eachEntitlementDetails.put("entitlementDisplayName", managedAttribute.getDisplayableName());
                    eachEntitlementDetails.put("entitlementValue", (String) managedAttribute.getValue());

                    if (managedAttribute.getOwner() != null) {
                        eachEntitlementDetails.put("entitlementOwner", managedAttribute.getOwner().getDisplayableName());
                    } else {
                        eachEntitlementDetails.put("entitlementOwner", "");
                    }
                    eachEntitlementDetails.put("isRequestable", String.valueOf(managedAttribute.isRequestable()));
                    entitlementsMap.put(managedAttributeID, eachEntitlementDetails);
                }
                finalResponseMap.put("totalCount", totalCount);
                finalResponseMap.put("entitlements", entitlementsMap);
            }
        }
        return finalResponseMap;
    }
}