//! Network smoke test mirroring macos/Tests/BilibiliSmoke.swift.
//!
//! Run explicitly:
//!   CARGO_HOME="$PWD/.cargo-home" cargo test -p livewatcher-core --test bilibili_live -- --ignored

use std::collections::HashMap;

use livewatcher_core::{Bilibili, FollowTarget, Room};

#[tokio::test]
#[ignore = "requires network access to api.live.bilibili.com"]
async fn bilibili_endpoints_smoke() {
    let api = Bilibili::new();

    // Short room ID and UID resolve to the same room.
    let via_short = api
        .resolve(FollowTarget::Room(6))
        .await
        .expect("resolve room 6");
    let via_uid = api
        .resolve(FollowTarget::Uid(via_short.uid))
        .await
        .expect("resolve uid");
    assert_eq!(via_uid.room_id, via_short.room_id);

    // Batch status endpoint.
    let batch = api
        .rooms(&[via_uid.uid, 672_328_094])
        .await
        .expect("batch rooms");
    assert!(batch.contains_key(&via_uid.uid));

    // Area metadata with a useful sub-area tree.
    let areas = api.areas().await.expect("areas");
    assert!(areas.iter().any(|area| area.id == via_uid.category_id));
    let virtual_area = areas
        .iter()
        .find(|area| area.id == 9)
        .expect("virtual streamer area");
    assert!(
        virtual_area.children.len() > 1,
        "虚拟主播分区没有返回可独立设置的二级分区"
    );

    // Enrichment must at least keep the batch data and add audience counts for
    // rooms that are currently live.
    let enriched = api.enrich(batch, &HashMap::<i64, Room>::new()).await;
    let live: Vec<Room> = enriched
        .values()
        .filter(|room| room.is_live())
        .cloned()
        .collect();
    if !live.is_empty() {
        assert!(
            live.iter().any(|room| room.online_rank_count.is_some()),
            "在线榜暂未返回直播间的房间观众人数"
        );
    }
    for room in enriched.values() {
        println!(
            "{} · {} · {} / {} · {}",
            room.display_name(),
            room.status_label(),
            room.category,
            room.subcategory,
            room.web_url()
        );
    }
}
