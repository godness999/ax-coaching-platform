// Synthetic D-ON-01 response, with the same fixed startup rows and nullable fields as API 7.1.
module.exports = function fixture() {
  const time = '2026-11-25T00:00:00.000000Z'
  const stages = ['ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN']
  const keys = ['DIRECTION', 'BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL',
    'DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']
  return {
    meta: { requestId: 'req_fixture', replayed: false },
    data: {
      profile: { creatorProfileId: '1', creatorName: null, workField: null, workshopName: null, representativeWorks: null, productionMethod: null,
        activityYears: null, region: null, regionCode: null, referenceLink: null, careerDescription: null, introduction: null, version: '0', createdAt: time, updatedAt: time },
      progress: { lastQuestionPath: null, brandIntroSeen: false, positions: { ABOUT: null, START: null, BRAND: null, DESIGN: null }, positionUpdatedAt: null },
      storyAnswers: ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL'].map((questionKey, sortOrder) => ({
        questionKey, sortOrder, storyAnswerId: String(sortOrder + 1), skipped: false, valid: false, answerText: null, detailText: null, summaryText: null,
        summarizedAt: null, followupText: null, summaryCurrent: false, version: '0', updatedAt: time,
      })),
      choiceItems: keys.map((itemKey, i) => ({
        itemKey, itemGroup: itemKey.split('_')[0], sortOrder: i < 1 ? 0 : i < 8 ? i - 1 : i - 8, choiceItemId: String(i + 1),
        generationNo: null, candidates: [], selectedCandidateId: null, approved: false, approvedAt: null, text: '', candidatesStale: false,
        pendingAiJobId: null, version: '0', updatedAt: time,
      })),
      checkpoints: stages.map(stageKey => ({ stageKey, status: 'NOT_BUILT', version: '0', sections: null, inputHash: null,
        builtAt: null, acceptedAt: null, acceptedResultId: null, currentInputHash: '1'.repeat(64) })),
      products: [], primaryProductId: null, resultHeads: [],
      status: { stages: stages.map(stageKey => ({ stageKey, ready: false, checkpointStatus: 'NOT_BUILT' })), complete: false,
        firstBlocked: { stageKey: 'ABOUT', reason: 'NOT_READY' } },
    },
  }
}
