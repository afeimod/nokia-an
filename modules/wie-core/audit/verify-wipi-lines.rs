// Independent reviewer tests. Included as a child of api::graphics only in
// the audit runner's private source copy. Production source is never edited.
use core::sync::atomic::{AtomicI32, AtomicU32, Ordering};
use crate::context::{WIPICContext, test::TestContext};
use wie_util::{ByteWrite, read_generic, write_generic};
use super::{FrameBuffer, WIPICGraphicsContext, WIPICGraphicsContextIdx as Idx};

fn reference_mix(destination: u16, source: u16, alpha: i32) -> u16 {
    let field = |shift: u32, mask: i32| {
        ((((destination as i32 >> shift) & mask) * (256 - alpha)
            + ((source as i32 >> shift) & mask) * alpha) >> 8) << shift
    };
    (field(11, 31) + field(5, 63) + field(0, 31)) as u16
}

fn context() -> TestContext {
    TestContext::with_system(wie_backend::System::new(
        alloc::boxed::Box::new(test_utils::TestPlatform::new()),
        "audit-pid", "audit-aid", wie_backend::DefaultTaskRunner,
    ))
}

async fn surface(context: &mut TestContext, operation: u32) -> (u32, wipi_types::wipic::WIPICIndirectPtr, u32) {
    let pgc = context.alloc_raw(core::mem::size_of::<WIPICGraphicsContext>() as u32).unwrap();
    super::init_context(context, pgc).await.unwrap();
    super::set_context(context, pgc, Idx::PixelopIdx, operation).await.unwrap();
    let framebuffer = FrameBuffer::new(context, 5, 2, 16).unwrap();
    let destination = context.alloc(core::mem::size_of::<wipi_types::wipic::WIPICFramebuffer>() as u32).unwrap();
    let address = context.data_ptr(destination).unwrap();
    write_generic(context, address, framebuffer.0).unwrap();
    let pixels = context.data_ptr(framebuffer.0.buf).unwrap();
    (pgc, destination, pixels)
}

fn reset(context: &mut TestContext, pixels: u32, colour: u16) {
    let bytes: alloc::vec::Vec<u8> = core::iter::repeat_n(colour.to_le_bytes(), 10).flatten().collect();
    context.write_bytes(pixels, &bytes).unwrap();
}

fn assert_row(context: &TestContext, pixels: u32, row: u32, expected: u16, label: &str) {
    for column in 0..5 {
        let actual: u16 = read_generic(context, pixels + (row * 5 + column) * 2).unwrap();
        assert_eq!(actual, expected, "{label}: column {column}, actual {actual:#06x}, expected {expected:#06x}");
    }
}

#[futures_test::test]
async fn audit_wipi_dynamic_alpha_line_matches_independent_equation() {
    static ALPHA: AtomicI32 = AtomicI32::new(128);
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == 0xf81f { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, ALPHA.load(Ordering::Relaxed)) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa001).await;
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 0).await.unwrap();
    reset(&mut context, pixels, 60 << 5);
    for (row, alpha) in [128, 129].into_iter().enumerate() {
        ALPHA.store(alpha, Ordering::Relaxed);
        super::draw_line(&mut context, destination, 0, row as i32, 4, row as i32, pgc).await.unwrap();
        assert_row(&context, pixels, row as u32, reference_mix(60 << 5, 0, alpha), "alpha line");
    }
}

#[futures_test::test]
async fn audit_wipi_alpha_transition_with_probe_key_matches_guest_line() {
    static ALPHA: AtomicI32 = AtomicI32::new(7);
    const KEY: u32 = 35 << 5;
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == KEY { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, ALPHA.load(Ordering::Relaxed)) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa101).await;
    // A 32-step green source distinguishes alpha 7 from 8, though the keyed
    // 35-step probe can hide that transition.
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 32 << 5).await.unwrap();
    reset(&mut context, pixels, 0);
    for (row, alpha) in [7, 8].into_iter().enumerate() {
        ALPHA.store(alpha, Ordering::Relaxed);
        super::draw_line(&mut context, destination, 0, row as i32, 4, row as i32, pgc).await.unwrap();
        assert_row(&context, pixels, row as u32, reference_mix(0, 32 << 5, alpha), "key on probe alpha line");
    }
}

#[futures_test::test]
async fn audit_wipi_changed_global_key_is_rechecked_for_line() {
    static KEY: AtomicU32 = AtomicU32::new(0xf81f);
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == KEY.load(Ordering::Relaxed) { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, 128) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa201).await;
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 0xf81f).await.unwrap();
    reset(&mut context, pixels, 0xffff);
    super::draw_line(&mut context, destination, 0, 0, 4, 0, pgc).await.unwrap();
    assert_row(&context, pixels, 0, 0xffff, "original key");
    KEY.store(0x1234, Ordering::Relaxed);
    super::draw_line(&mut context, destination, 0, 1, 4, 1, pgc).await.unwrap();
    assert_row(&context, pixels, 1, reference_mix(0xffff, 0xf81f, 128), "old key now ordinary source");
}

#[futures_test::test]
async fn audit_wipi_changed_global_key_can_make_an_ordinary_line_transparent() {
    static KEY: AtomicU32 = AtomicU32::new(0x1234);
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == KEY.load(Ordering::Relaxed) { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, 128) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa301).await;
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 0xf81f).await.unwrap();
    reset(&mut context, pixels, 0xffff);
    super::draw_line(&mut context, destination, 0, 0, 4, 0, pgc).await.unwrap();
    assert_row(&context, pixels, 0, reference_mix(0xffff, 0xf81f, 128), "ordinary source");
    KEY.store(0xf81f, Ordering::Relaxed);
    super::draw_line(&mut context, destination, 0, 1, 4, 1, pgc).await.unwrap();
    assert_row(&context, pixels, 1, 0xffff, "new key");
}

#[futures_test::test]
async fn audit_wipi_initial_alpha_fit_matches_guest_line() {
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == 0xf81f { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, 31) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa501).await;
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 0).await.unwrap();
    reset(&mut context, pixels, 59 << 5);
    super::draw_line(&mut context, destination, 0, 0, 4, 0, pgc).await.unwrap();
    assert_row(&context, pixels, 0, reference_mix(59 << 5, 0, 31), "first alpha fit");
}

#[futures_test::test]
async fn audit_wipi_all_ordinary_alpha_values_draw_guest_equivalent_lines() {
    static ALPHA: AtomicI32 = AtomicI32::new(128);
    let mut context = context();
    context.set_guest_function(|_, args| if args[1] == 0xf81f { args[0] } else {
        reference_mix(args[0] as u16, args[1] as u16, ALPHA.load(Ordering::Relaxed)) as u32
    });
    let (pgc, destination, pixels) = surface(&mut context, 0xa401).await;
    super::set_context(&mut context, pgc, Idx::FgPixelIdx, 0).await.unwrap();
    for alpha in core::iter::once(128).chain(0..=256).chain(core::iter::once(128)) {
        ALPHA.store(alpha, Ordering::Relaxed);
        reset(&mut context, pixels, 60 << 5);
        super::draw_line(&mut context, destination, 0, 0, 4, 0, pgc).await.unwrap();
        for column in 0..5 {
            let actual: u16 = read_generic(&context, pixels + column * 2).unwrap();
            assert_eq!(actual, reference_mix(60 << 5, 0, alpha), "alpha {alpha}, column {column}");
        }
    }
}
