// SPDX-License-Identifier: Apache-2.0
//! The arms' order: random, and the same again for the same seed.

/// `SplitMix64`: small, and good enough to put arms in an order nobody chose.
#[derive(Clone, Debug)]
pub struct Order(u64);

impl Order {
    /// The order this seed gives.
    #[must_use]
    pub const fn new(seed: u64) -> Self {
        Self(seed)
    }

    fn next(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut mixed = self.0;
        mixed = (mixed ^ (mixed >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        mixed = (mixed ^ (mixed >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        mixed ^ (mixed >> 31)
    }

    /// A number below `end`, each as likely.
    fn below(&mut self, end: u64) -> u64 {
        let fair = u64::MAX - u64::MAX % end;
        loop {
            let number = self.next();
            if number < fair {
                return number % end;
            }
        }
    }

    /// A place in a list of `length`.
    #[cfg(test)]
    pub(crate) fn place(&mut self, length: usize) -> usize {
        usize::try_from(self.below(length as u64)).unwrap_or(0)
    }

    /// Puts `items` in the next order.
    pub fn shuffle<T>(&mut self, items: &mut [T]) {
        for last in (1..items.len()).rev() {
            let other = self.below(last as u64 + 1);
            items.swap(last, usize::try_from(other).unwrap_or(last));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_seed_gives_its_order_again_and_every_order_comes() {
        let first = |seed| {
            let mut items = [0, 1, 2];
            Order::new(seed).shuffle(&mut items);
            items
        };
        assert_eq!(first(7), first(7));
        let mut counts = std::collections::HashMap::new();
        for seed in 0..6000 {
            *counts.entry(first(seed)).or_insert(0) += 1;
        }
        assert_eq!(counts.len(), 6);
        assert!(
            counts.values().all(|count| (850..1150).contains(count)),
            "{counts:?}"
        );
        // SplitMix64's published first output for the seed 0.
        assert_eq!(Order::new(0).next(), 0xE220_A839_7B1D_CDAF);
    }
}
