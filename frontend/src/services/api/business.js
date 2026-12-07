import { getAiJob, cancelAiJob } from './aiJobs.js'
import { buildCheckpoint, acceptCheckpoint } from './checkpoints.js'
import { requestGeneration, selectCandidate, editCandidate, approveChoice } from './choices.js'
import { getOnboarding } from './onboarding.js'
import { prepareWorkDocument, getWorkDocument, getDocumentDetail, saveDocumentRevision, getDocumentRevision, listDocumentRevisions, confirmDocumentRevision, selectGeneratedRevision, requestDescriptionGeneration, getDescriptionJob, cancelDescriptionJob } from './productDescriptions.js'
import { createProduct, patchProduct, uploadImage, replaceImage, patchImage, fetchImageFile, requestCutout, requestCompositions, approveReview } from './products.js'
import { getCreatorProfile, patchCreatorProfile } from './profile.js'
import { putProgress } from './progress.js'
import { listResults, readResultHistory } from './results.js'
import { patchStoryAnswer, summarizeStoryAnswer, requestStoryFollowup } from './story.js'
import { listWorks, getWork, createWork, patchWork } from './workProjects.js'
import { requestComposition, getCompositions, selectComposition, getCompositionJob, cancelCompositionJob } from './workCompositions.js'
import { requestReview, listReviews, getReview, decideSuggestion, applySuggestions, getReviewJob, cancelReviewJob } from './contentReviews.js'

export function bindBusinessApi(transport) {
  return Object.fromEntries(Object.entries({
    getAiJob, cancelAiJob,
    buildCheckpoint, acceptCheckpoint,
    requestGeneration, selectCandidate, editCandidate, approveChoice,
    getOnboarding,
    prepareWorkDocument, getWorkDocument, getDocumentDetail, saveDocumentRevision, getDocumentRevision, listDocumentRevisions, confirmDocumentRevision, selectGeneratedRevision, requestDescriptionGeneration, getDescriptionJob, cancelDescriptionJob,
    createProduct, patchProduct, uploadImage, replaceImage, patchImage, fetchImageFile, requestCutout, requestCompositions, approveReview,
    getCreatorProfile, patchCreatorProfile,
    putProgress,
    listResults, readResultHistory,
    patchStoryAnswer, summarizeStoryAnswer, requestStoryFollowup,
    listWorks, getWork, createWork, patchWork,
    requestComposition, getCompositions, selectComposition, getCompositionJob, cancelCompositionJob,
    requestReview, listReviews, getReview, decideSuggestion, applySuggestions, getReviewJob, cancelReviewJob,
  }).map(([name, method]) => [name, method.bind(null, transport)]))
}
