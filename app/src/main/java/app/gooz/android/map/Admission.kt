package app.gooz.android.map

import app.gooz.android.data.TourPlan

import org.json.JSONObject

data class Admission(val id: String, val nodeId: String, val label: String, val days: Set<Int>) {
    companion object {
        fun parse(json: JSONObject): Admission {
            val days = json.getJSONArray("days")
            return Admission(json.getString("id"), json.getString("nodeId"), json.getString("label"),
                (0 until days.length()).map(days::getInt).toSet())
        }
    }
}
fun TourPlan.chooseAdmission(admission: Admission) = copy(entryId = admission.nodeId, admissionId = admission.id, resumeId = null)
fun TourPlan.admission(venue: VenueMap, day: Int) = venue.admissions.find { it.id == admissionId && it.nodeId == entryId && day in it.days }
