package com.hisabbondhu.app.data.remote

import com.hisabbondhu.app.data.remote.dto.ApproveRequest
import com.hisabbondhu.app.data.remote.dto.ApproveResponse
import com.hisabbondhu.app.data.remote.dto.AuthResponse
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.BusinessListResponse
import com.hisabbondhu.app.data.remote.dto.CodeRequest
import com.hisabbondhu.app.data.remote.dto.ContactRequest
import com.hisabbondhu.app.data.remote.dto.JoinRequestList
import com.hisabbondhu.app.data.remote.dto.JoinResponse
import com.hisabbondhu.app.data.remote.dto.MessCodeRequest
import com.hisabbondhu.app.data.remote.dto.MessCodeResponse
import com.hisabbondhu.app.data.remote.dto.MessState
import com.hisabbondhu.app.data.remote.dto.MyMealsRequest
import com.hisabbondhu.app.data.remote.dto.OkResponse
import com.hisabbondhu.app.data.remote.dto.OtpRequest
import com.hisabbondhu.app.data.remote.dto.OtpRequestResponse
import com.hisabbondhu.app.data.remote.dto.PhonePrivateRequest
import com.hisabbondhu.app.data.remote.dto.ProfileRequest
import com.hisabbondhu.app.data.remote.dto.ProposalDto
import com.hisabbondhu.app.data.remote.dto.PullRequest
import com.hisabbondhu.app.data.remote.dto.PullResponse
import com.hisabbondhu.app.data.remote.dto.PushRequest
import com.hisabbondhu.app.data.remote.dto.PushResponse
import com.hisabbondhu.app.data.remote.dto.RedeemRequest
import com.hisabbondhu.app.data.remote.dto.ReferralApplyRequest
import com.hisabbondhu.app.data.remote.dto.ReferralSummary
import com.hisabbondhu.app.data.remote.dto.RefreshRequest
import com.hisabbondhu.app.data.remote.dto.ReportRequest
import com.hisabbondhu.app.data.remote.dto.RoleRequest
import com.hisabbondhu.app.data.remote.dto.PartyShareDto
import com.hisabbondhu.app.data.remote.dto.SharedLedgerDto
import com.hisabbondhu.app.data.remote.dto.SharedLedgerList
import com.hisabbondhu.app.data.remote.dto.UsageRequest
import com.hisabbondhu.app.data.remote.dto.UserResponse
import com.hisabbondhu.app.data.remote.dto.VerifyOtpRequest
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

interface HisabApi {
    @POST("v1/auth/request-otp")
    suspend fun requestOtp(@Body body: OtpRequest): OtpRequestResponse

    @POST("v1/auth/verify-otp")
    suspend fun verifyOtp(@Body body: VerifyOtpRequest): AuthResponse

    @POST("v1/auth/logout")
    suspend fun logout(@Body body: RefreshRequest): OkResponse

    @PUT("v1/account/profile")
    suspend fun updateProfile(@Body body: ProfileRequest): UserResponse

    @GET("v1/businesses")
    suspend fun businesses(): BusinessListResponse

    @POST("v1/businesses/link")
    suspend fun linkBusiness(@Body body: BusinessDto): BusinessDto

    @POST("v1/businesses")
    suspend fun createBusiness(@Body body: BusinessDto): BusinessDto

    @DELETE("v1/businesses/{id}")
    suspend fun deleteBusiness(@Path("id") id: String): OkResponse

    @PUT("v1/businesses/{id}")
    suspend fun updateBusiness(@Path("id") id: String, @Body body: BusinessDto): BusinessDto

    @POST("v1/businesses/{id}/sync/push")
    suspend fun push(
        @Path("id") businessId: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: PushRequest,
    ): PushResponse

    @POST("v1/businesses/{id}/sync/pull")
    suspend fun pull(@Path("id") businessId: String, @Body body: PullRequest): PullResponse

    @POST("v1/mess/join")
    suspend fun joinMess(@Body body: CodeRequest): JoinResponse

    @GET("v1/mess/requests")
    suspend fun myJoinRequests(): JoinRequestList

    @DELETE("v1/mess/requests/{id}")
    suspend fun removeJoinRequest(@Path("id") id: String): OkResponse

    @POST("v1/mess/requests/{id}/approve")
    suspend fun approveJoin(@Path("id") id: String, @Body body: ApproveRequest): ApproveResponse

    @GET("v1/mess/{id}")
    suspend fun mess(@Path("id") id: String): MessState

    @PUT("v1/mess/{id}/code")
    suspend fun messCode(@Path("id") id: String, @Body body: MessCodeRequest): MessCodeResponse

    @PUT("v1/mess/{id}/me")
    suspend fun messPhonePrivate(@Path("id") id: String, @Body body: PhonePrivateRequest): OkResponse

    @PUT("v1/mess/{id}/members/{party}")
    suspend fun setMessRole(@Path("id") id: String, @Path("party") party: String, @Body body: RoleRequest): OkResponse

    @DELETE("v1/mess/{id}/members/{party}")
    suspend fun removeMessMember(@Path("id") id: String, @Path("party") party: String): OkResponse

    @POST("v1/mess/{id}/meals")
    suspend fun setMyMeals(@Path("id") id: String, @Body body: MyMealsRequest): OkResponse

    @POST("v1/mess/{id}/proposals")
    suspend fun propose(@Path("id") id: String, @Body body: ProposalDto): OkResponse

    @POST("v1/mess/{id}/proposals/{pid}/approve")
    suspend fun approveProposal(@Path("id") id: String, @Path("pid") proposal: String): OkResponse

    @DELETE("v1/mess/{id}/proposals/{pid}")
    suspend fun removeProposal(@Path("id") id: String, @Path("pid") proposal: String): OkResponse

    @POST("v1/mess/{id}/report")
    suspend fun reportMess(@Path("id") id: String, @Body body: ReportRequest): OkResponse

    @GET("v1/shared")
    suspend fun sharedLedgers(): SharedLedgerList

    @POST("v1/shared/join")
    suspend fun joinShared(@Body body: CodeRequest): SharedLedgerDto

    @GET("v1/shared/party/{business}/{party}")
    suspend fun partyShare(@Path("business") business: String, @Path("party") party: String): PartyShareDto

    @PUT("v1/shared/party/{business}/{party}")
    suspend fun makePartyShare(@Path("business") business: String, @Path("party") party: String): PartyShareDto

    @GET("v1/shared/{id}")
    suspend fun sharedLedger(@Path("id") id: String): SharedLedgerDto

    @DELETE("v1/shared/{id}")
    suspend fun endShared(@Path("id") id: String): OkResponse

    @DELETE("v1/account")
    suspend fun deleteAccount(): OkResponse

    @POST("v1/public/contact")
    suspend fun contact(@Body body: ContactRequest): OkResponse

    @POST("v1/usage")
    suspend fun usage(@Body body: UsageRequest): OkResponse

    @GET("v1/referral")
    suspend fun referral(): ReferralSummary

    @POST("v1/referral/apply")
    suspend fun applyReferral(@Body body: ReferralApplyRequest): ReferralSummary

    @POST("v1/referral/redeem")
    suspend fun redeemPoints(@Body body: RedeemRequest): ReferralSummary
}

/** Separate interface used only by the token authenticator (no auth header, no recursion). */
interface RefreshApi {
    @POST("v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): AuthResponse
}
