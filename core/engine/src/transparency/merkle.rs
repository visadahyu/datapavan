//! The tree of a log (RFC 9162, 2.1): what an entry and a node hash to, and the way from an entry up to the root.

use super::{Hash, sha256};

/// The hash of an entry: its checksum, the submitter's signature and the submitter's key hash.
pub(super) fn leaf(checksum: &Hash, signature: &[u8; 64], key_hash: &Hash) -> Hash {
    sha256(&[&[0], checksum, signature, key_hash])
}

fn node(left: &Hash, right: &Hash) -> Hash {
    sha256(&[&[1], left, right])
}

/// The root that `path` leads to from `leaf`, the entry `index` of a tree of `size` (RFC 9162, 2.1.3.2). `None` where
/// there is no such entry, or its path has another length.
pub(super) fn root(leaf: Hash, index: u64, size: u64, path: &[Hash]) -> Option<Hash> {
    if index >= size {
        return None;
    }
    let mut path = path.iter();
    let mut hash = leaf;
    // The entry's place in its row, and the place of the row's last node.
    let (mut place, mut last) = (index, size - 1);
    while last > 0 {
        if place & 1 == 1 {
            hash = node(path.next()?, &hash);
        } else if place < last {
            hash = node(&hash, path.next()?);
        }
        // Else the row's last node has no sibling, and stands in the next row as it is.
        place >>= 1;
        last >>= 1;
    }
    path.next().is_none().then_some(hash)
}

#[cfg(test)]
pub(super) mod tests {
    use super::{Hash, node, root, sha256};

    /// RFC 9162's own definitions (2.1.1 and 2.1.3.1), from the root down.
    pub(in super::super) fn tree(leaves: &[Hash]) -> Hash {
        if let [leaf] = leaves {
            return *leaf;
        }
        let (left, right) = leaves.split_at(leaves.len().next_power_of_two() / 2);
        node(&tree(left), &tree(right))
    }

    pub(in super::super) fn path(index: usize, leaves: &[Hash]) -> Vec<Hash> {
        if leaves.len() < 2 {
            return Vec::new();
        }
        let half = leaves.len().next_power_of_two() / 2;
        let (left, right) = leaves.split_at(half);
        let (mut below, beside) = if index < half {
            (path(index, left), tree(right))
        } else {
            (path(index - half, right), tree(left))
        };
        below.push(beside);
        below
    }

    #[test]
    fn every_entry_of_every_small_tree_leads_to_its_root() {
        let leaves: Vec<Hash> = (0..=130_u8).map(|at| sha256(&[&[0, at]])).collect();
        for size in 1..=leaves.len() {
            let leaves = &leaves[..size];
            let top = tree(leaves);
            for (index, leaf) in leaves.iter().enumerate() {
                let path = path(index, leaves);
                let up = |index: usize, size: usize, path: &[Hash]| {
                    root(*leaf, index as u64, size as u64, path)
                };
                assert_eq!(up(index, size, &path), Some(top), "{index} of {size}");
                assert_eq!(up(size, size, &path), None);
                assert_eq!(up(index, size, &[&path[..], &[top]].concat()), None);
                if let Some((_, shorter)) = path.split_last() {
                    assert_eq!(up(index, size, shorter), None);
                }
                if index > 0 {
                    assert_ne!(up(index - 1, size, &path), Some(top));
                }
            }
        }
        assert_eq!(root(leaves[0], 0, 0, &[]), None);
    }
}
